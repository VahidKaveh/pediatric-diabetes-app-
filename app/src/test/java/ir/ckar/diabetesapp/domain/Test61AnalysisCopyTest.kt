package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Test61AnalysisCopyTest {
    private fun ms(iso: String) = java.time.Instant.parse(iso).toEpochMilli()

    @Test fun simpleAnalysisIsShortProseSeparateFromDoctorReport() {
        val values = listOf(120.0, 135.0, 190.0, 210.0, 145.0, 260.0, 128.0, 170.0)
        val logs = values.mapIndexed { i, v ->
            LogEntry(
                id = "g$i", kind = EntryKind.GLUCOSE, status = "done",
                occurredAtMs = ms("2026-01-05T0${i}:00:00Z"),
                glucose = v,
                label = if (i % 2 == 0) "دو ساعت بعد غذا" else "ناشتا / قبل صبحانه",
            )
        }
        val stats = rangeStats(
            logs, ms("2026-01-01T00:00:00Z"), ms("2026-01-15T00:00:00Z"),
        )
        val text = simpleAnalysisFa(stats, days = 14, hasTitrationProposal = false)
        assertTrue(text.lines().size <= 6)
        assertTrue(text.length <= ANALYSIS_MAX_CHARS)
        assertTrue(text.contains("داخل هدف پزشک"))
        assertTrue(text.contains("جدول گزارش پزشک جداست"))
        assertTrue(text.contains("دوز را خودتان عوض نکنید"))
        assertFalse(text.contains("|"))
        assertFalse(text.contains("HbA1c"))
        assertFalse(text.contains("وعده قطعی"))
        assertFalse(text.contains("اطمینان"))
        assertFalse(text.contains("گزارش غذا"))
    }

    @Test fun oldTableAnalysisIsNotShownAgain() {
        val table = """
            | روز | صبح | ظهر | شب |
            |---|---|---|---|
            | شنبه | ۱۲۰ | ۱۹۰ | ۲۱۰ |
            | یکشنبه | ۱۳۰ | ۲۰۰ | ۱۸۰ |
        """.trimIndent()
        assertNull(normalizeAnalysisFa(table))
    }

    @Test fun storedAnalysisKeepsOnlyShortProse() {
        val raw = buildString {
            appendLine("بیشتر قندها داخل هدف بوده‌اند.")
            appendLine("| روز | قند |")
            appendLine("|---|---|")
            appendLine("افت قند ثبت نشده است.")
            repeat(10) { appendLine("جمله اضافه شماره $it برای طولانی شدن تحلیل است.") }
        }
        val text = normalizeAnalysisFa(raw)!!
        assertTrue(text.lines().size <= ANALYSIS_MAX_LINES)
        assertTrue(text.length <= ANALYSIS_MAX_CHARS)
        assertFalse(text.contains("|"))
        assertTrue(text.contains("بیشتر قندها"))
    }

    @Test fun noReadingsSaysDataIsNotEnough() {
        val stats = rangeStats(
            emptyList(), ms("2026-01-01T00:00:00Z"),
            ms("2026-01-15T00:00:00Z"),
        )
        val text = simpleAnalysisFa(stats, 14, false)
        assertTrue(text.contains("تست قند کافی ثبت نشده"))
        assertTrue(text.lines().size <= 6)
    }
}
