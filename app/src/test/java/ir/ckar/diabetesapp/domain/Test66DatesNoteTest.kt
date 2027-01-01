package ir.ckar.diabetesapp.domain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
class Test66DatesNoteTest {
 @Test fun gregorianNoteBecomesJalali() {
  assertEquals("قند قبل خواب ۱۱ دی حدود ساعت ۰۰:۰۶",
   displayDatesFa("قند قبل خواب ۱ ژانویه حدود ساعت ۰۰:۰۶", 2027))
  assertEquals("۱۱ دی ۱۴۰۵", displayDatesFa("2027-01-01"))
  assertFalse(displayDatesFa("2026-12-31").contains("2026"))
 }
}
