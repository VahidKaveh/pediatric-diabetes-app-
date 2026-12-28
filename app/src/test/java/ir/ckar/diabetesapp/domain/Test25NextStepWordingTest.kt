package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** test25: future next-step wording must not contradict itself.
 *  Defect: «وقت تست قند دو ساعت بعد میان‌وعده است — ساعت ۲۰:۵۴.
 *  فعلاً کاری لازم نیست.» shown before the due time. */
class Test25NextStepWordingTest {
    @Test fun twoHourSnackFutureWording() {
        assertEquals(
            "قند دو ساعت بعد میان‌وعده",
            futureStepTitleFa("وقت تست قند دو ساعت بعد میان‌وعده است."),
        )
    }

    @Test fun allAlarmTitlesBecomePlainFutureSteps() {
        val cases = mapOf(
            "وقت تست قند دو ساعت بعد ناهار است." to "قند دو ساعت بعد ناهار",
            "وقت چک دوباره قند بعد غذای چرب است." to "چک دوباره قند بعد غذای چرب",
            "وقت تست دوباره افت قند است." to "تست دوباره افت قند",
            "روز بیماری: وقت چک دوباره قند و کتون است." to
                "روز بیماری: چک دوباره قند و کتون",
            "وقت چک دوباره کتون است؛ نتیجه را ثبت کن." to "چک دوباره کتون",
            "بازه قند ناشتا و بیداری است؛ قند ناشتا را بگیر." to "قند ناشتا",
            "وقت تست قند قبل ناهار است." to "قند قبل ناهار",
            "وقت تست قند قبل میان‌وعده است." to "قند قبل میان‌وعده",
            "وقت تست قند قبل شام است." to "قند قبل شام",
            "قبل خواب قند را بگیر." to "قند قبل خواب",
            "وقت تست قند شب است (طبق برنامه پزشک)." to "قند شب",
            "وقت انسولین پایه است." to "انسولین پایه",
        )
        for ((alarm, expected) in cases) {
            val got = futureStepTitleFa(alarm)
            assertEquals(alarm, expected, got)
            assertFalse(got.contains("وقت"))
            assertFalse(got.contains("است"))
        }
    }

    @Test fun combinedAlarmTitlesStayPlain() {
        val got = futureStepTitleFa(
            "وقت تست قند دو ساعت بعد شام است. + قبل خواب قند را بگیر.",
        )
        assertEquals("قند دو ساعت بعد شام + قند قبل خواب", got)
    }

    @Test fun injectionWarningIsCalmButKeepsCaution() {
        fun meal(id: String, w: String) = LogEntry(
            id = id, clientMutationId = id, kind = EntryKind.MEAL,
            status = "injected", occurredAtMs = tehranWallToMs(w)!!,
            meal = MealKey.SNACK, glucose = 200.0, foodUnits = 2.0,
            actualUnits = 5.0, finalUnits = 5.0,
        )
        val entries = listOf(
            meal("a", "2027-01-10T16:55"),
            meal("b", "2027-01-10T18:54"),
        )
        val warning = todaySummary(
            entries, tehranWallToMs("2027-01-10T19:20")!!,
        ).injectionWarningFa
        assertTrue(warning != null)
        assertTrue(warning!!.contains("انسولین قبلی هنوز اثر دارد"))
        assertTrue(warning.contains("برای تزریق بعدی اول با برنامه حساب کن"))
        assertFalse(warning.contains("هشدار:"))
        assertFalse(warning.contains("دوباره نزن"))
    }
}
