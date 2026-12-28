package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Illness-day food warning: clear warning + simple alternative
 * for fatty/heavy/fried/sweet/sugary-drink selections, never a
 * ban, and never against needed carbohydrate. Synthetic and
 * bank foods only.
 */
class IllnessFoodTest {
    private fun bank(id: String): FoodItem =
        FoodBank.ITEMS.first { it.id == id }

    private fun custom(nameFa: String) = FoodItem(
        id = "custom:test", nameFa = nameFa,
        categoryFa = "خوراکی‌های من", referenceLabelFa = "۱۰۰ گرم",
        carbsTypicalG = 30.0, carbsMinG = 30.0, carbsMaxG = 30.0,
        foodUnitsTypical = 2.0, foodUnitsMin = 2.0,
        foodUnitsMax = 2.0,
    )

    @Test fun noWarningWhenNotIllOrNotSelected() {
        assertNull(illnessFoodWarning(bank("soda"), 1.0, illness = false))
        assertNull(illnessFoodWarning(bank("soda"), 0.0, illness = true))
        assertTrue(
            illnessFoodWarnings(
                listOf(SelectedFood(bank("french-fries"), 1.0)),
                illness = false,
            ).isEmpty(),
        )
    }

    @Test fun sugaryDrinkWarnsWithAlternativeAndException() {
        val w = illnessFoodWarning(bank("soda"), 1.0, illness = true)
        assertNotNull(w)
        assertEquals(setOf(IllnessFoodKind.SUGARY_DRINK), w!!.kinds)
        assertTrue(w.messageFa.contains("ممنوع نیست"))
        assertTrue(w.messageFa.contains("آب، دوغ ساده یا چای تلخ"))
        assertTrue(w.messageFa.contains("نفخ"))
        // Needed carbohydrate is never talked away.
        assertTrue(w.messageFa.contains("حذفش نکن"))
        assertTrue(w.messageFa.contains("قندش پایین"))
    }

    @Test fun friedAndHeavyFastFoodWarns() {
        val fries = illnessFoodWarning(
            bank("french-fries"), 1.0, illness = true)!!
        assertTrue(IllnessFoodKind.FRIED in fries.kinds)
        assertTrue(fries.alternativeFa.contains("سیب‌زمینی آب‌پز"))
        val burger = illnessFoodWarning(
            bank("hamburger"), 1.0, illness = true)!!
        assertTrue(IllnessFoodKind.FATTY_HEAVY in burger.kinds)
        assertTrue(burger.alternativeFa.contains("مرغ پخته"))
        val cake = illnessFoodWarning(
            bank("birthday-cake"), 1.0, illness = true)!!
        assertTrue(IllnessFoodKind.SWEET in cake.kinds)
    }

    @Test fun simpleSickDayFoodsDoNotWarn() {
        for (id in listOf(
            "water", "diet-soda", "cooked-rice", "sangak", "chicken",
            "apple", "yogurt-100", "boiled-potato", "ash-jo",
            "shir-berenj", "fereni", "petit-beurre", "popcorn",
            "burger-bun", "dry-bread", "pancake", "rice-cake",
            "dried-fruit-chips", "shrimp", "milk", "egg",
        )) {
            assertNull(id, illnessFoodWarning(bank(id), 1.0, true))
        }
    }

    @Test fun fatLoadScalesWithSelectedAmount() {
        // 8 g fat per reference: one portion is fine, two are a
        // heavy 16 g fat load.
        val food = custom("خوراک خانگی").copy(fatTypicalG = 8.0)
        assertNull(illnessFoodWarning(food, 1.0, illness = true))
        val w = illnessFoodWarning(food, 2.0, illness = true)
        assertNotNull(w)
        assertTrue(IllnessFoodKind.FATTY_HEAVY in w!!.kinds)
    }

    @Test fun customFoodNamesAreCheckedWithoutFalseBans() {
        assertNotNull(
            illnessFoodWarning(custom("کیک خانگی"), 1.0, true))
        assertNotNull(
            illnessFoodWarning(custom("نوشابه"), 1.0, true))
        assertNotNull(
            illnessFoodWarning(custom("مرغ سوخاری خانگی"), 1.0, true))
        assertNull(
            illnessFoodWarning(custom("نوشابه رژیمی"), 1.0, true))
        assertNull(
            illnessFoodWarning(
                custom("میگو پخته بدون پوشش سوخاری"), 1.0, true))
        assertNull(
            illnessFoodWarning(custom("سوپ مرغ خانگی"), 1.0, true))
    }

    @Test fun selectionWarningsKeepOrderAndSkipSimpleFoods() {
        val warnings = illnessFoodWarnings(
            listOf(
                SelectedFood(bank("cooked-rice"), 2.0),
                SelectedFood(bank("soda"), 1.0),
                SelectedFood(bank("chips"), 1.0),
            ),
            illness = true,
        )
        assertEquals(listOf("soda", "chips"), warnings.map { it.foodId })
        assertTrue(warnings.all { "ممنوع نیست" in it.messageFa })
        assertTrue(warnings.none { "نخورد" in it.messageFa })
    }
}
