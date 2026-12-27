package ir.example.diabetesapp.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardTextTest {

    private val migrationLike =
        "دفتر و صف نسخه قبلی داخل حافظه وب‌ویو بوده و این نسخه نیتیو نمی‌تواند " +
            "آن را مستقیم بخواند؛ هیچ داده‌ای پاک نشده و سر جایش می‌ماند. " +
            "مسیر امن: اگر پیش از ارتقا فایل پشتیبان گرفته‌ای، همین حالا بازیابی کن؛ " +
            "وگرنه آدرس سرور را وارد کن تا دفتر از سرور بیاید."

    @Test fun longWarningBecomesAccordion() {
        assertTrue(isLongCardText(migrationLike))
        assertFalse(isLongCardText("قند تازه بگیر."))
        assertFalse(isLongCardText("همه‌چیز انجام شده. خیالت راحت."))
    }

    @Test fun summaryIsFirstSentenceNotWholeText() {
        val summary = cardSummaryFa(migrationLike)
        assertTrue(summary.length < migrationLike.length)
        assertTrue(summary.endsWith("؛") || summary.endsWith("."))
        assertTrue(migrationLike.startsWith(summary.dropLast(1)))
    }

    @Test fun explicitSummaryWins() {
        assertEquals(
            "خلاصه کوتاه",
            cardSummaryFa(migrationLike, "خلاصه کوتاه"),
        )
    }

    @Test fun shortTextSummaryIsItself() {
        assertEquals("قند تازه بگیر.", cardSummaryFa("قند تازه بگیر."))
    }

    @Test fun noSentenceBreakFallsBackToWordCut() {
        val long = "واژه ".repeat(60).trim()
        val summary = cardSummaryFa(long)
        assertTrue(summary.length <= 115)
        assertTrue(summary.endsWith("…"))
    }
}
