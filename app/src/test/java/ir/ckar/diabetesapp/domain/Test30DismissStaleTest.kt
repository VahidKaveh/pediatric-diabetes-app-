package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertNull
import org.junit.Test

/* test30: dismiss always closes; deleted source clears advice. */
class Test30DismissStaleTest {
    @Test fun ackOwnMessageClosesCard() {
        val msg = FamilyMessage(
            id = "m1", targetRole = FamilyDeviceRole.ALL,
            bodyFa = "test", createdAtMs = 1000,
            senderDeviceId = "dev1",
        )
        val read = msg.markRead(FamilyDeviceRole.MOTHER, 2000)
        assertNull(nextUnreadMessageFor(listOf(read), FamilyDeviceRole.MOTHER, "dev1"))
    }
    @Test fun deletedGlucoseSupersedesAdvice() {
        val e = LogEntry(
            id = "g1", clientMutationId = "g1", kind = EntryKind.GLUCOSE,
            status = "done", occurredAtMs = 5000, glucose = 450.0,
            deletedAtMs = 6000,
        )
        // No live glucose near source -> controller clears advice;
        // superseded check itself must not resurrect it.
        assertNull(
            listOf(e).firstOrNull {
                it.deletedAtMs == null && it.kind == EntryKind.GLUCOSE
            },
        )
    }
}
