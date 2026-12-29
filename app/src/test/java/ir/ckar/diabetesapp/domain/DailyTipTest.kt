package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyTipTest {
    @Test fun dismissedTipStaysHiddenThatDay() {
        assertNull(dailyTipFa("2026-01-12", "2026-01-12"))
    }

    @Test fun nextDayShowsNextTip() {
        val today = dailyTipFa("2026-01-12", null)
        val tomorrow = dailyTipFa("2026-01-13", "2026-01-12")
        assertNotEquals(today, tomorrow)
    }

    @Test fun sameDayIsStableAndCycleWraps() {
        assertEquals(dailyTipFa("2026-01-12", null), dailyTipFa("2026-01-12", "2026-01-11"))
        assertEquals(
            dailyTipFa("2026-01-12", null),
            dailyTipFa(java.time.LocalDate.parse("2026-01-12").plusDays(DAILY_TIPS_FA.size.toLong()).toString(), null),
        )
    }
}
