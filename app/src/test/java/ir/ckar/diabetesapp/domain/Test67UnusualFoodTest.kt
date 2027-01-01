package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** test67: unusual amount of ANY food/snack needs an input
 * recheck — 12 glasses of milk was only the example. */
class Test67UnusualFoodTest {
    private fun food(id: String) =
        FoodBank.ITEMS.first { it.id == id }

    @Test fun twelveGlassesOfMilkWarns() {
        val w = unusualFoodAmountsFa(
            listOf(SelectedFood(food("milk"), 12.0)))
        assertEquals(1, w.size)
        assertTrue(w.single().contains("غیرعادی"))
    }

    @Test fun hugeBreadAndZeroUnitFoodWarnToo() {
        assertTrue(unusualFoodAmountsFa(
            listOf(SelectedFood(food("sangak"), 40.0))).isNotEmpty())
        assertTrue(unusualFoodAmountsFa(
            listOf(SelectedFood(food("egg"), 20.0))).isNotEmpty())
    }

    @Test fun ordinaryMealDoesNotWarn() {
        val w = unusualFoodAmountsFa(listOf(
            SelectedFood(food("sangak"), 2.7),
            SelectedFood(food("milk"), 1.0),
            SelectedFood(food("egg"), 2.0),
        ))
        assertTrue(w.isEmpty())
    }

    @Test fun motherWordingIsSimple() {
        val w = unusualFoodAmountsFa(
            listOf(SelectedFood(food("milk"), 12.0)), mother = true)
        assertTrue(w.single().contains("خیلی زیاده"))
        assertTrue(w.single().contains("دوباره چک کن"))
    }
}
