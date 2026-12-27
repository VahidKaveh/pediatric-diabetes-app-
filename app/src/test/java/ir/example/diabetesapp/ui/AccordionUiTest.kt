package ir.example.diabetesapp.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ir.example.diabetesapp.ui.components.InfoCard
import ir.example.diabetesapp.ui.components.Tone
import ir.example.diabetesapp.ui.theme.DiabetesTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The migration-card defect, as a regression test: a long warning
 * starts collapsed (title + summary + «بیشتر بخوان»), opens on tap,
 * and collapses again with «بستن».
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class AccordionUiTest {
    @get:Rule val composeRule = createComposeRule()

    private val fullText =
        "دفتر و صف نسخه قبلی داخل حافظه وب‌ویو بوده و این نسخه نیتیو نمی‌تواند " +
            "آن را مستقیم بخواند؛ هیچ داده‌ای پاک نشده و سر جایش می‌ماند. " +
            "مسیر امن: اگر پیش از ارتقا فایل پشتیبان گرفته‌ای، همین حالا بازیابی کن؛ " +
            "وگرنه آدرس سرور را وارد کن تا دفتر از سرور بیاید. هشدار مهم: ثبت‌هایی " +
            "که در نسخه قبلی هنوز ارسال نشده بودند، نه در فایل پشتیبان هستند نه روی سرور."

    @Test fun longCardStartsCollapsedOpensAndCloses() {
        composeRule.setContent {
            DiabetesTheme {
                InfoCard(
                    fullText, Tone.DANGER,
                    titleFa = "داده نسخه قبلی روی این گوشی هست",
                    summaryFa = "هیچ داده‌ای پاک نشده.",
                )
            }
        }
        composeRule.onNodeWithText("داده نسخه قبلی روی این گوشی هست")
            .assertIsDisplayed()
        composeRule.onNodeWithText("هیچ داده‌ای پاک نشده.").assertIsDisplayed()
        composeRule.onNodeWithText("بیشتر بخوان").assertIsDisplayed()
        // Full text is not on screen while collapsed.
        composeRule.onNodeWithText(fullText).assertDoesNotExist()

        composeRule.onNodeWithText("بیشتر بخوان").performClick()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithText("بستن").assertIsDisplayed()

        composeRule.onNodeWithText("بستن").performClick()
        composeRule.onNodeWithText(fullText).assertDoesNotExist()
        composeRule.onNodeWithText("بیشتر بخوان").assertIsDisplayed()
    }

    @Test fun shortCardShowsInFullWithoutToggle() {
        composeRule.setContent {
            DiabetesTheme {
                InfoCard("قند تازه بگیر.", Tone.WARN, titleFa = "توجه")
            }
        }
        composeRule.onNodeWithText("قند تازه بگیر.").assertIsDisplayed()
        composeRule.onNodeWithText("بیشتر بخوان").assertDoesNotExist()
    }
}
