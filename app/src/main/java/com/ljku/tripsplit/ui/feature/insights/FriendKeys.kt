package com.ljku.tripsplit.ui.feature.insights

import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.TripIdentity
import com.ljku.tripsplit.ui.design.avatarKey

/**
 * Groups the same friend across trips for the Insights and Profile summaries. This is a display
 * convenience only: it never feeds identity, permissions or money, which always go by member id
 * within one trip.
 *
 * - This phone's own member in each trip (from [identities]) is always [ME].
 * - A member claimed by a device is keyed by that device (Member.claimedBy, an anonymous uid),
 *   whatever name they use.
 * - An unclaimed member is keyed by the normalised clean name, so "Devang" in two trips shows as
 *   one friend. Two different unclaimed people with the same name are shown together; a claimed
 *   person and an unclaimed one with the same name stay separate.
 *
 * The key is the same one the avatar colour uses, so a friend's colour matches every trip.
 */
internal class FriendKeys(private val identities: Map<String, TripIdentity>) {

    fun keyOf(member: Member): String {
        if (identities[member.tripId]?.memberId == member.id) return ME
        return member.avatarKey()
    }

    companion object {
        const val ME = "me"
    }
}
