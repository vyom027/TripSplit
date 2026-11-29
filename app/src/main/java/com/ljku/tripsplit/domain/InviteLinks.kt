package com.ljku.tripsplit.domain

import android.net.Uri
import java.util.UUID

object InviteLinks {
    const val HTTPS_HOST = "trip-split-f7805.web.app"
    const val APP_SCHEME = "tripsplit"

    fun newToken(): String =
        UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "").take(8)

    fun httpsJoin(token: String): String = "https://$HTTPS_HOST/join-trip/$token"

    fun appJoin(token: String): String = "$APP_SCHEME://join-trip/$token"

    /**
     * One person's invite. No separate code: the link already carries it, and Join with a link
     * accepts the link or this whole message (see [extractToken]). The web page for the link shows
     * the code for anyone who needs it.
     */
    fun shareMessage(memberName: String, tripName: String, token: String): String =
        "Join \"$tripName\" on TripSplit as $memberName.\n\n" +
            "Tap this link to join:\n${httpsJoin(token)}\n\n" +
            "This link is only for $memberName. If it opens in your browser, open TripSplit, " +
            "tap Join with a link and paste this message."

    fun parseToken(uri: Uri?): String? {
        if (uri == null) return null
        val host = uri.host ?: return null
        val path = uri.path ?: ""
        return when {
            uri.scheme == APP_SCHEME && (host == "join-trip" || host == "invite" || host == "join" || host == "j") ->
                uri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment
            (uri.scheme == "https" || uri.scheme == "http") &&
                (host == HTTPS_HOST || host == "trip-split-f7805.web.app" || host == "trip-split-f7805.firebaseapp.com" || host == "tripsplit.app") &&
                (path.startsWith("/join-trip/") || path.startsWith("/invite/") || path.startsWith("/join/") || path.startsWith("/j/")) ->
                uri.lastPathSegment
            else -> null
        }
    }

    fun extractToken(input: String): String {
        val trimmed = input.trim()
        val uri = try { Uri.parse(trimmed) } catch (_: Exception) { null }
        val parsed = parseToken(uri)
        if (parsed != null && parsed.isNotBlank()) return parsed
        val knownPrefixes = listOf("/join-trip/", "/invite/", "/join/", "/j/")
        for (prefix in knownPrefixes) {
            if (trimmed.contains(prefix)) {
                // The token ends at the first whitespace, so a whole pasted invite message works too.
                return trimmed.substringAfterLast(prefix).takeWhile { !it.isWhitespace() }
                    .substringBefore("?").substringBefore("/")
            }
        }
        // Extract 24-40 char hex token if whole message was pasted
        val hexMatch = Regex("[a-fA-F0-9]{24,40}").find(trimmed)
        if (hexMatch != null) return hexMatch.value
        return trimmed
    }
}
