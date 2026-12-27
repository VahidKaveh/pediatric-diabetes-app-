package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyTipTest {
    @Test fun dismissedTipStaysHiddenThatDay() {
        assertNull(dailyTipFa("2026-12-28", "2026-12-28"))
    }

    @Test fun nextDayShowsNextTip() {
        val today = dailyTipFa("2026-12-28", null)
        val tomorrow = dailyTipFa("2026-12-29", "2026-12-28")
        assertNotEquals(today, tomorrow)
    }

    @Test fun sameDayIsStableAndCycleWraps() {
        assertEquals(dailyTipFa("2026-12-28", null), dailyTipFa("2026-12-28", "2026-12-27"))
        assertEquals(
            dailyTipFa("2026-12-28", null),
            dailyTipFa(java.time.LocalDate.parse("2026-12-28").plusDays(DAILY_TIPS_FA.size.toLong()).toString(), null),
        )
    }
}
