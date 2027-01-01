package ir.ckar.diabetesapp.ui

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

    /* test67 screenshots: untitled short card repeated its whole
       text as heading AND body; titled alwaysExpanded card ate
       its summary/reason sentence. */
    @Test fun untitledShortCardBodyIsEmptyNotRepeat() {
        val text = "فقط چک شب، انسولین پایه، تست دوباره افت و چک کتون " +
            "برای ایمنی با رمز مدیر خاموش می‌شوند؛ بقیه را همین‌جا " +
            "می‌شود روشن و خاموش کرد."
        val summary = cardSummaryFa(text)
        assertEquals("", cardBodyFa(text, summary))
        assertEquals("", cardBodyDisplayFa(
            text, null, summary, expandable = false,
            expanded = false, alwaysExpanded = true))
    }

    @Test fun titledAlwaysExpandedKeepsFullTextOnce() {
        val reason = "قند ۵۰ زیر حد افت ۷۰ است؛ انسولین نزن."
        val text = reason + " جمع کربوهیدرات ۶۶٫۹ گرم است."
        assertEquals(text, cardBodyDisplayFa(
            text, "قند پایین است", reason, expandable = false,
            expanded = false, alwaysExpanded = true))
    }

    @Test fun titledExpandedAccordionShowsRemainderOnly() {
        val summary = "خلاصه کوتاه."
        val text = summary + " ادامه توضیح اینجاست و تکرار نمی‌شود."
        assertEquals("ادامه توضیح اینجاست و تکرار نمی‌شود.",
            cardBodyDisplayFa(text, "عنوان", summary,
                expandable = true, expanded = true,
                alwaysExpanded = false))
        assertEquals("", cardBodyDisplayFa(text, "عنوان", summary,
            expandable = true, expanded = false,
            alwaysExpanded = false))
    }

    @Test fun noSentenceBreakFallsBackToWordCut() {
        val long = "واژه ".repeat(60).trim()
        val summary = cardSummaryFa(long)
        assertTrue(summary.length <= 115)
        assertTrue(summary.endsWith("…"))
    }
}
