package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/* test46: father->mother must not arrive on father's phone;
   mother->father likewise. Live: msg 00:17 target mother,
   sender device 62 father; device 102 mother syncing. */
class Test46FamilyDeliveryTest {
    private fun msg(target: FamilyDeviceRole, sender: String) =
        FamilyMessage(
            id = "m-$sender-${target.wire}", targetRole = target,
            bodyFa = "پیام", createdAtMs = 1_000L,
            senderLabelFa = sender, senderDeviceId = sender,
        )

    @Test fun fatherToMotherOnlyMotherReceives() {
        val m = msg(FamilyDeviceRole.MOTHER, "62")
        assertTrue(isFamilyMessageRecipient(m, FamilyDeviceRole.MOTHER))
        assertFalse(isFamilyMessageRecipient(m, FamilyDeviceRole.FATHER))
        assertFalse(isFamilyMessageRecipient(m, FamilyDeviceRole.CHILD))
        assertNotNull(nextUnreadMessageFor(
            listOf(m), FamilyDeviceRole.MOTHER, "102"))
        assertNull(nextUnreadMessageFor(
            listOf(m), FamilyDeviceRole.FATHER, "62"))
    }

    @Test fun motherToFatherOnlyFatherReceives() {
        val m = msg(FamilyDeviceRole.FATHER, "102")
        assertTrue(isFamilyMessageRecipient(m, FamilyDeviceRole.FATHER))
        assertFalse(isFamilyMessageRecipient(m, FamilyDeviceRole.MOTHER))
        assertNull(nextUnreadMessageFor(
            listOf(m), FamilyDeviceRole.MOTHER, "102"))
        assertNotNull(nextUnreadMessageFor(
            listOf(m), FamilyDeviceRole.FATHER, "62"))
    }

    @Test fun allReachesEveryExplicitRole() {
        val m = msg(FamilyDeviceRole.ALL, "62")
        assertTrue(isFamilyMessageRecipient(m, FamilyDeviceRole.MOTHER))
        assertTrue(isFamilyMessageRecipient(m, FamilyDeviceRole.FATHER))
        val read = m.markRead(FamilyDeviceRole.MOTHER, 2_000L)
        assertFalse(isFamilyMessageRecipient(read, FamilyDeviceRole.MOTHER))
        assertTrue(isFamilyMessageRecipient(read, FamilyDeviceRole.FATHER))
    }

    @Test fun allMessageVisibleOnSenderPhoneToo() {
        /* test36 standing behaviour, kept in test46. */
        val m = msg(FamilyDeviceRole.ALL, "62")
        assertTrue(isFamilyMessageRecipient(
            m, FamilyDeviceRole.FATHER, deviceId = "62"))
        assertTrue(isFamilyMessageRecipient(
            m, FamilyDeviceRole.MOTHER, deviceId = "102"))
    }

    @Test fun unsetRoleReceivesNothingTargeted() {
        val m = msg(FamilyDeviceRole.MOTHER, "62")
        assertFalse(isFamilyMessageRecipient(
            m, FamilyDeviceRole.MOTHER, roleExplicit = false))
        assertNull(nextUnreadMessageFor(
            listOf(m), FamilyDeviceRole.MOTHER, "102",
            roleExplicit = false))
    }

    @Test fun readTargetedMessageStops() {
        val m = msg(FamilyDeviceRole.MOTHER, "62")
            .markRead(FamilyDeviceRole.MOTHER, 2_000L)
        assertFalse(isFamilyMessageRecipient(m, FamilyDeviceRole.MOTHER))
        assertNull(nextUnreadMessageFor(
            listOf(m), FamilyDeviceRole.MOTHER, "102"))
    }
}
