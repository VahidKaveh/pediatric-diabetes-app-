package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test63: 2026-12-31 night snack — confirm button stayed grey. */
class Test63ConfirmGateTest {

    @Test fun typedActualEqualToProposalNeedsNoReason() {
        // 13 typed, 13 proposed, no duplicate clash: enabled.
        val gate = confirmInjectGate(
            actualText = "13", proposedUnits = 13.0,
            duplicateWarning = false, reason = "",
            warningsAcked = true,
        )
        assertTrue(gate.enabled)
        assertEquals(null, gate.hintFa)
        // Persian digits behave the same.
        assertTrue(confirmInjectGate(
            "۱۳", 13.0, false, "", true).enabled)
        // Blank actual (proposal stands) is enabled too.
        assertTrue(confirmInjectGate(
            "", 13.0, false, "", true).enabled)
    }

    @Test fun storedReasonSatisfiesDuplicateWarning() {
        // Record already carries duplicateReason; the field is
        // prefilled with it, so the button is live at once.
        val gate = confirmInjectGate(
            actualText = "13", proposedUnits = 13.0,
            duplicateWarning = true,
            reason = "اصلاحی با میان‌وعده یکجا شد",
            warningsAcked = true,
        )
        assertTrue(gate.enabled)
    }

    @Test fun missingReasonDisablesWithClearHint() {
        val dup = confirmInjectGate("13", 13.0, true, "", true)
        assertFalse(dup.enabled)
        assertTrue(dup.hintFa!!.contains("کادر «دلیل»"))
        val differs = confirmInjectGate("10", 13.0, false, "", true)
        assertFalse(differs.enabled)
        assertTrue(differs.hintFa!!.contains("فرق دارد"))
        // Writing the reason enables both.
        assertTrue(confirmInjectGate(
            "10", 13.0, false, "کمتر زدم", true).enabled)
    }

    @Test fun invalidActualAndUnackedWarningsBlock() {
        assertFalse(confirmInjectGate(
            "99", 13.0, false, "دلیل", true).enabled)
        assertFalse(confirmInjectGate(
            "abc", 13.0, false, "دلیل", true).enabled)
        val ack = confirmInjectGate("", 13.0, false, "", false)
        assertFalse(ack.enabled)
        assertTrue(ack.hintFa!!.contains("تیک"))
    }

    @Test fun pendingWarningsNeverRepeat() {
        val rapid = "هنوز از انسولین سریع قبلی اثر مانده است؛ دوز " +
            "وعده طبق دستور پزشک است."
        val shown = visiblePendingWarnings(
            listOf(rapid, rapid, "قند بالاست؛ کتون را تست کن."),
            duplicateWarning = true,
        )
        // Duplicate card supersedes the rapid warning; no repeats.
        assertEquals(listOf("قند بالاست؛ کتون را تست کن."), shown)
        val noDup = visiblePendingWarnings(
            listOf(rapid, rapid), duplicateWarning = false)
        assertEquals(listOf(rapid), noDup)
    }

    @Test fun syncFailureCopyIsPlainWithClearAction() {
        assertTrue(SYNC_FAILED_MOTHER_FA.contains("پاک نشده"))
        assertTrue(SYNC_FAILED_MOTHER_FA.contains("همین حالا همگام کن"))
        assertTrue(SYNC_FAILED_MOTHER_FA.contains("دوباره نزن"))
        assertFalse(SYNC_FAILED_MOTHER_FA.contains("صندوق"))
        val reason = failedSyncReasonMotherFa(
            "کاهش به‌خاطر انسولین فعال با تزریق‌های ثبت‌شده " +
                "نمی‌خواند و ذخیره نمی‌شود.")
        assertTrue(reason.contains("تلاش دوباره"))
        assertTrue(reason.contains("دوباره نزن"))
        assertFalse(reason.contains("انسولین فعال"))
    }
}
