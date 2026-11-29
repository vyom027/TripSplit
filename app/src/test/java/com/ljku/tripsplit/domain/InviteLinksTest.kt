package com.ljku.tripsplit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * android.net.Uri is a stub in JVM tests, so these run through extractToken's text fallback,
 * which is the path a pasted invite message takes on a phone too.
 */
class InviteLinksTest {

    private val token = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun wholeShareMessagePastesToItsToken() {
        val message = InviteLinks.shareMessage("Asha Rao", "Goa trip", token)
        assertEquals(token, InviteLinks.extractToken(message))
    }

    @Test
    fun bareLinkAndBareCodeStillWork() {
        assertEquals(token, InviteLinks.extractToken(InviteLinks.httpsJoin(token)))
        assertEquals(token, InviteLinks.extractToken("  $token\n"))
    }

    @Test
    fun shareMessageFollowsCopyRules() {
        val message = InviteLinks.shareMessage("Asha", "Goa", token)
        assertFalse(message.contains('!'))
        assertFalse(message.any { Character.isSurrogate(it) })
    }
}
