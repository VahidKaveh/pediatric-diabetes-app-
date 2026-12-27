package ir.example.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSourceLayerTest {
    @Test fun everyItemHasLayerConfidenceAndReference() {
        assertEquals(249, FoodBank.ITEMS.size)
        val layers = setOf("doctor_rule", "package_label",
            "iranian_academic", "usda", "family_recipe",
            "low_confidence_fallback")
        for (item in FoodBank.ITEMS) {
            assertTrue(item.id, item.sourceLayer in layers)
            assertTrue(item.id, item.sourceNoteFa.isNotBlank())
            assertTrue(item.id, item.confidenceFa.isNotBlank())
            assertTrue(item.id, item.referenceLabelFa.isNotBlank())
            assertTrue(item.id, item.carbsMaxG >= item.carbsTypicalG)
            if (item.referenceGrams != null) {
                assertTrue(item.id,
                    item.carbsMaxG <= item.referenceGrams!! + 0.01)
            }
        }
        // Doctor rule wins for everyday staples.
        assertEquals("doctor_rule",
            FoodBank.byId("cooked-rice")?.sourceLayer
                ?: FoodBank.ITEMS.first { it.familyRule }.sourceLayer)
    }

    @Test fun recipeWeighedCalculation() {
        // 300 g carbs in 2000 g cooked food; 250 g eaten = 37.5 g.
        assertEquals(15.0,
            recipeCarbsPer100g(listOf(200.0, 100.0), 2000.0)!!, 0.001)
        assertEquals(37.5,
            recipeEatenCarbsG(listOf(200.0, 100.0), 2000.0, 250.0)!!,
            0.001)
        // Unknown ingredient never becomes zero.
        assertNull(recipeEatenCarbsG(listOf(200.0, null), 2000.0, 250.0))
        assertNull(recipeCarbsPer100g(listOf(10.0), 0.0))
    }
}
