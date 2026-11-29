package com.ljku.tripsplit.ui.feature.insights

import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.TripIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FriendKeysTest {

    private val identities = mapOf(
        "goa" to TripIdentity("goa", "me-goa", MemberRole.MANAGER, "t1"),
        "manali" to TripIdentity("manali", "me-manali", MemberRole.MEMBER, "t2"),
    )
    private val keys = FriendKeys(identities)

    @Test
    fun unclaimedMembersAreGroupedByNormalisedName() {
        val goaRahul = Member("r1", "goa", "Rahul")
        val manaliRahul = Member("r2", "manali", "  rahul (You)")
        assertEquals(keys.keyOf(goaRahul), keys.keyOf(manaliRahul))
        // A claimed Rahul elsewhere doesn't absorb an unclaimed one.
        val claimedRahul = Member("r3", "manali", "Rahul", claimedBy = "uid-rahul")
        assertNotEquals(keys.keyOf(goaRahul), keys.keyOf(claimedRahul))
    }

    @Test
    fun sameDeviceIsTheSameFriendWhateverTheName() {
        val a = Member("a1", "goa", "Priya", claimedBy = "uid-priya")
        val b = Member("b1", "manali", "Priya S", claimedBy = "uid-priya")
        assertEquals(keys.keyOf(a), keys.keyOf(b))
    }

    @Test
    fun thisPhonesOwnMembersAreMe() {
        assertEquals(FriendKeys.ME, keys.keyOf(Member("me-goa", "goa", "Asha")))
        assertEquals(FriendKeys.ME, keys.keyOf(Member("me-manali", "manali", "V", claimedBy = "uid-me")))
        assertNotEquals(FriendKeys.ME, keys.keyOf(Member("me-goa", "manali", "Asha")))
    }
}
