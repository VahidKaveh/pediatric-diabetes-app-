package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Test61FamilyMessagesTest {
    private fun msg(
        id: String, at: Long, target: FamilyDeviceRole = FamilyDeviceRole.MOTHER,
        senderDevice: String = "father-phone",
        senderRole: FamilyDeviceRole = FamilyDeviceRole.FATHER,
        replyTo: String? = null, serverAt: Long? = null,
    ) = FamilyMessage(
        id = id, targetRole = target, bodyFa = "پیام $id",
        createdAtMs = at, senderLabelFa = senderRole.labelFa,
        senderDeviceId = senderDevice, senderRole = senderRole,
        replyToId = replyTo, serverAtMs = serverAt,
    )

    @Test fun senderNeverReceivesOwnTargetedOrAll() {
        assertFalse(isFamilyMessageRecipient(
            msg("1", 1), FamilyDeviceRole.MOTHER, true, "father-phone"))
        assertFalse(isFamilyMessageRecipient(
            msg("2", 2, FamilyDeviceRole.ALL),
            FamilyDeviceRole.FATHER, true, "father-phone"))
        assertTrue(isFamilyMessageRecipient(
            msg("1", 1), FamilyDeviceRole.MOTHER, true, "mother-phone"))
    }

    @Test fun secondMessageQueuesBehindFirstAndReceiptsAreIndependent() {
        val first = msg("1", 1000)
        val second = msg("2", 2000)
        assertEquals("1", nextUnreadMessageFor(
            listOf(second, first), FamilyDeviceRole.MOTHER, "mother-phone")?.id)
        val firstRead = first.markRead(
            FamilyDeviceRole.MOTHER, 3000, "mother-phone")
        assertEquals("2", nextUnreadMessageFor(
            listOf(second, firstRead), FamilyDeviceRole.MOTHER, "mother-phone")?.id)
        assertFalse(second.isReadBy(FamilyDeviceRole.MOTHER, "mother-phone"))
    }

    @Test fun presenceDisablesInactiveChildAndOwnOnlyRole() {
        val presence = FamilyPresence(
            mapOf(FamilyDeviceRole.MOTHER to 1, FamilyDeviceRole.FATHER to 1,
                FamilyDeviceRole.CHILD to 0), known = true)
        assertTrue(presence.canSendTo(
            FamilyDeviceRole.MOTHER, FamilyDeviceRole.FATHER, true))
        assertFalse(presence.canSendTo(
            FamilyDeviceRole.CHILD, FamilyDeviceRole.FATHER, true))
        assertFalse(presence.canSendTo(
            FamilyDeviceRole.FATHER, FamilyDeviceRole.FATHER, true))
        assertTrue(presence.canSendTo(
            FamilyDeviceRole.ALL, FamilyDeviceRole.FATHER, true))
    }

    @Test fun serverStampAndReplySurviveMergeAndCodec() {
        val local = msg("r", 1000, FamilyDeviceRole.FATHER,
            "mother-phone", FamilyDeviceRole.MOTHER, replyTo = "1")
        val server = local.copy(createdAtMs = 5000, serverAtMs = 5000)
        val merged = mergeFamilyMessages(listOf(local), listOf(server)).single()
        assertEquals(5000L, merged.displayAtMs)
        assertEquals("1", merged.replyToId)
        val roundTrip = familyMessageFromMap(familyMessageToMap(merged))!!
        assertEquals(FamilyDeviceRole.MOTHER, roundTrip.senderRole)
        assertEquals(5000L, roundTrip.serverAtMs)
    }

    @Test fun receiptTimeIsTehran() {
        val at = tehranWallToMs("2027-01-10T21:30")!!
        val read = msg("1", at).markRead(FamilyDeviceRole.MOTHER, at, "m")
        assertTrue(read.receiptFa().contains("۲۱:۳۰ تهران"))
    }
}
