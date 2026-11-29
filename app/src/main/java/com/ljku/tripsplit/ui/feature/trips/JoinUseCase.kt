package com.ljku.tripsplit.ui.feature.trips

import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.domain.InviteLinks
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.sync.JoinResult
import kotlinx.coroutines.CancellationException

/** What happened when this phone tried to use an invite link or code. */
internal sealed interface JoinOutcome {
    /** Linked to the trip. [alreadyOnDevice] = it was already here as the same person (no network needed). */
    data class Joined(
        val tripId: String,
        val tripName: String?,
        val memberName: String?,
        val alreadyOnDevice: Boolean,
    ) : JoinOutcome

    /** This phone is already someone else in the trip, so the link was not used. */
    data class AlreadyInTrip(
        val tripId: String,
        val linkName: String,
        val myName: String?,
        val managerLink: Boolean,
    ) : JoinOutcome

    data class AlreadyClaimed(val memberName: String) : JoinOutcome
    data object NotFound : JoinOutcome
    data object Offline : JoinOutcome
    data class Failed(val message: String) : JoinOutcome

    /** The text doesn't contain anything that looks like an invite token. */
    data object Invalid : JoinOutcome
}

/**
 * The one place that turns an invite link / code into a trip on this phone. Used by the deep-link
 * host ([JoinInviteHost]) and the "Join a trip" sheet on the trips screen.
 */
internal class JoinUseCase(private val container: AppContainer) {
    private val repository = container.repository

    /** Extracts the token from a pasted link, message or bare code; null when nothing usable is there. */
    fun parseToken(input: String): String? {
        if (input.isBlank()) return null
        val token = InviteLinks.extractToken(input).trim()
        return token.takeIf { TokenPattern.matches(it) }
    }

    /**
     * Looks the token up locally first. Returns null when the trip isn't on this phone (the caller
     * then needs [joinRemote]).
     */
    suspend fun findLocal(token: String): JoinOutcome? {
        // This phone's own link (members don't keep their token on the member row, only here).
        container.userPreferences.identities.value.values.firstOrNull { it.token == token }?.let { mine ->
            val trip = try {
                repository.getTrip(mine.tripId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (trip != null) return JoinOutcome.Joined(trip.id, trip.name, nameOf(mine.memberId), alreadyOnDevice = true)
        }
        val found = try {
            repository.findByInviteToken(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val (trip, member) = found ?: return null
        val mine = repository.myMemberId(trip.id)
        return when {
            mine == member.id -> JoinOutcome.Joined(trip.id, trip.name, member.cleanName, alreadyOnDevice = true)
            // Redeeming someone else's link would silently swap who this phone is in the trip
            // (and could take the manager role away), so stop and explain instead.
            mine != null -> JoinOutcome.AlreadyInTrip(
                tripId = trip.id,
                linkName = member.cleanName,
                myName = nameOf(mine),
                managerLink = member.role == MemberRole.MANAGER,
            )
            else -> null
        }
    }

    /** Redeems the token through the sync engine (needs the network). */
    suspend fun joinRemote(token: String): JoinOutcome {
        val result = try {
            container.sync.join(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            JoinResult.Failed("Couldn't join right now. Check your connection and try again.")
        }
        return when (result) {
            is JoinResult.Joined -> {
                val prefs = container.userPreferences
                if (prefs.displayName.value.isBlank() && result.memberName.isNotBlank()) {
                    prefs.setDisplayName(result.memberName)
                }
                val tripName = try {
                    repository.getTrip(result.tripId)?.name
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                JoinOutcome.Joined(result.tripId, tripName, result.memberName, alreadyOnDevice = result.alreadyMember)
            }
            is JoinResult.AlreadyInTrip -> JoinOutcome.AlreadyInTrip(
                tripId = result.tripId,
                linkName = result.linkName,
                myName = result.myName,
                managerLink = result.managerLink,
            )
            is JoinResult.AlreadyClaimed -> JoinOutcome.AlreadyClaimed(result.memberName)
            JoinResult.NotFound -> JoinOutcome.NotFound
            JoinResult.Offline -> JoinOutcome.Offline
            is JoinResult.Failed -> JoinOutcome.Failed(result.message)
        }
    }

    /** Full flow for pasted text: parse, local lookup, then the network. */
    suspend fun join(input: String): JoinOutcome {
        val token = parseToken(input) ?: return JoinOutcome.Invalid
        return findLocal(token) ?: joinRemote(token)
    }

    private suspend fun nameOf(memberId: String): String? = try {
        repository.getMember(memberId)?.cleanName
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        // Invite tokens are hex (v2) or UUID-like (v1). Anything else can't be a Firestore doc id either.
        val TokenPattern = Regex("^[A-Za-z0-9_-]{8,128}$")
    }
}

/** User-facing explanation for an outcome that didn't end in a joined trip. */
internal fun JoinOutcome.problemMessage(fromDeepLink: Boolean): String = when (this) {
    is JoinOutcome.AlreadyClaimed ->
        "This invite was already used by $memberName's phone. Ask the trip manager to reset the link."
    JoinOutcome.NotFound -> "This link isn't valid anymore."
    JoinOutcome.Offline ->
        if (fromDeepLink) "You're offline. Connect to the internet and open the link again."
        else "You're offline. Connect to the internet and try again."
    is JoinOutcome.Failed -> message
    JoinOutcome.Invalid -> "That doesn't look like an invite link or code. Check it and try again."
    is JoinOutcome.AlreadyInTrip -> {
        val link = if (managerLink) "This is the manager link." else "This link is for $linkName."
        val me = if (myName.isNullOrBlank()) "This phone is already someone else in this trip"
        else "This phone is already $myName in this trip"
        "$link $me, so nothing changed."
    }
    is JoinOutcome.Joined -> ""
}

/** Short title for the problem card. */
internal fun JoinOutcome.problemTitle(): String = when (this) {
    is JoinOutcome.AlreadyClaimed -> "Invite already used"
    JoinOutcome.NotFound, JoinOutcome.Invalid -> "Link not valid"
    JoinOutcome.Offline -> "You're offline"
    is JoinOutcome.Failed -> "Couldn't join"
    is JoinOutcome.AlreadyInTrip -> "Already in this trip"
    is JoinOutcome.Joined -> "Joined"
}

/** Whether trying the same token again could help. */
internal val JoinOutcome.canRetry: Boolean
    get() = this is JoinOutcome.Offline || this is JoinOutcome.Failed
