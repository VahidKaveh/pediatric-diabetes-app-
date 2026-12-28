package ir.ckar.diabetesapp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import ir.ckar.diabetesapp.domain.FoodBank
import ir.ckar.diabetesapp.domain.illnessFoodWarning
import ir.ckar.diabetesapp.ui.screens.MealFoodScreen
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The food picker shows ONE page (6 foods) plus «نمایش بیشتر»;
 * at the end the button is gone. Checked at normal and large
 * system font, with screenshots. Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class FoodPickerUiTest {
    @get:Rule val composeRule = createComposeRule()
    private val out =
        File(System.getProperty("screenshot.dir") ?: "build/screenshots")

    private fun pageState(hasMore: Boolean = true) = MealUiState(
        meal = MealKind.SNACK,
        categoriesFa = listOf("خوراکی‌های من", "لبنیات", "میوه"),
        queryFa = "شیر",
        foods = listOf(
            FoodUiItem("milk", "شیر ساده", "۱ لیوان", "۱ واحد غذا"),
            FoodUiItem("chocolate-milk", "شیر کاکائو", "۱ لیوان", "۱٫۵ واحد غذا"),
            FoodUiItem("banana-milk", "شیرموز", "۱ لیوان", "۲ واحد غذا"),
            FoodUiItem("shir-berenj", "شیربرنج", "۱ کاسه", "۲ واحد غذا"),
            FoodUiItem("strained-yogurt", "ماست چکیده", "۱ کاسه", "۱ واحد غذا"),
            FoodUiItem("doogh", "دوغ ساده", "۲ لیوان", "۱ واحد غذا"),
        ),
        hasMoreFoods = hasMore,
        moreFoodsLabelFa = if (hasMore) {
            "نمایش بیشتر (۲۰ خوراکی دیگر)"
        } else null,
        foodCountLabelFa = "از ۲۶ خوراکی، ۶ تا اینجاست",
    )

    private fun screen(
        state: MealUiState, onShowMore: () -> Unit = {},
    ): @Composable () -> Unit = {
        MealFoodScreen(
            state = state, onSearch = {}, onCategory = {},
            onQuantityChange = { _, _ -> }, onContinue = {},
            onBack = {}, onShowMore = onShowMore,
        )
    }

    @Test fun onePageOfSixPlusShowMoreButton() {
        var clicks = 0
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme { screen(pageState()) { clicks++ }() }
        }
        for (name in listOf(
            "شیر ساده", "شیر کاکائو", "شیرموز",
            "شیربرنج", "ماست چکیده", "دوغ ساده",
        )) {
            composeRule.onNodeWithText(name).assertExists()
        }
        composeRule.onNodeWithText("از ۲۶ خوراکی، ۶ تا اینجاست")
            .assertExists()
        composeRule.onRoot()
            .captureRoboImage(File(out, "32-meal-food-paged.png"))
        composeRule.onNodeWithText("نمایش بیشتر (۲۰ خوراکی دیگر)")
            .performScrollTo().performClick()
        assertEquals(1, clicks)
    }

    @Test fun noShowMoreButtonAtTheEnd() {
        composeRule.setContent {
            DiabetesTheme { screen(pageState(hasMore = false))() }
        }
        composeRule.onNodeWithText("شیر ساده").assertExists()
        composeRule.onNodeWithText("نمایش بیشتر", substring = true)
            .assertDoesNotExist()
    }

    @Test fun emptyStatesExplainThemselves() {
        composeRule.setContent {
            DiabetesTheme {
                screen(MealUiState(queryFa = "ززززز"))()
            }
        }
        composeRule.onNodeWithText(
            "خوراکی پیدا نشد. اسمش را ساده‌تر بنویس یا از دسته‌ها انتخاب کن.")
            .assertExists()
    }

    @Test fun emptyCategoryState() {
        composeRule.setContent {
            DiabetesTheme {
                screen(
                    MealUiState(
                        categoriesFa = listOf("خوراکی‌های من"),
                        selectedCategoryFa = "خوراکی‌های من",
                    ),
                )()
            }
        }
        composeRule.onNodeWithText("در این دسته هنوز خوراکی نیست.")
            .assertExists()
    }

    @Test fun illnessWarningShowsInSelectedFoodCard() {
        val soda = FoodBank.ITEMS.first { it.id == "soda" }
        val warning = illnessFoodWarning(soda, 1.0, illness = true)!!
        composeRule.setContent {
            DiabetesTheme {
                screen(
                    MealUiState(
                        meal = MealKind.LUNCH,
                        illness = true,
                        canContinue = true,
                        foods = listOf(
                            FoodUiItem(
                                "soda", "نوشابه معمولی", "نصف لیوان",
                                "۱ واحد غذا", quantity = 1.0,
                                illnessWarningFa = warning.messageFa,
                            ),
                        ),
                    ),
                )()
            }
        }
        composeRule.onNodeWithText("هشدار غذای بیماری")
            .performScrollTo().assertExists()
        composeRule.onNodeWithText("ممنوع نیست", substring = true)
            .assertExists()
        composeRule.onNodeWithText("دوغ ساده", substring = true)
            .assertExists()
        // Warning only: continuing is never blocked.
        composeRule.onNodeWithText("ادامه").assertIsEnabled()
    }

    @Test fun noIllnessWarningWithoutIllnessTick() {
        composeRule.setContent {
            DiabetesTheme {
                screen(
                    MealUiState(
                        meal = MealKind.LUNCH,
                        illness = false,
                        canContinue = true,
                        foods = listOf(
                            FoodUiItem(
                                "soda", "نوشابه معمولی", "نصف لیوان",
                                "۱ واحد غذا", quantity = 1.0,
                            ),
                        ),
                    ),
                )()
            }
        }
        composeRule.onNodeWithText("نوشابه معمولی").assertExists()
        composeRule.onNodeWithText("هشدار غذای بیماری")
            .assertDoesNotExist()
    }

    @Test fun largeFontStillShowsPageAndButton() {
        var clicks = 0
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides
                        Density(density.density, fontScale = 1.6f)
                ) {
                    screen(pageState()) { clicks++ }()
                }
            }
        }
        composeRule.onNodeWithText("شیر ساده").assertExists()
        composeRule.onRoot()
            .captureRoboImage(File(out, "33-meal-food-paged-large-font.png"))
        composeRule.onNodeWithText("نمایش بیشتر (۲۰ خوراکی دیگر)")
            .performScrollTo().performClick()
        assertEquals(1, clicks)
    }
}
