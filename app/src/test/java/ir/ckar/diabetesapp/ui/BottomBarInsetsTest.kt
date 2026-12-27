package ir.ckar.diabetesapp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Regression for the real-phone test4 defect: a translucent layer at
 * the bottom covered the sticky action buttons. On a small screen
 * with 1.6x font and the migration accordion above it, both pairing
 * buttons must be fully inside the window and tappable.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h640dp-xhdpi")
class BottomBarInsetsTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun pairingButtonsFullyVisibleAndTappableSmallScreenLargeFont() {
        var backClicked = false
        composeRule.setContent {
            DiabetesTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 1.6f)
                ) {
                    Box(Modifier.fillMaxSize()) {
                        DiabetesApp(
                            AppUiState(
                                destination = Destination.PAIRING,
                                migrationWarningFa = "دفتر نسخه قبلی داخل حافظه وب‌ویو بوده و " +
                                    "این نسخه نمی‌تواند آن را مستقیم بخواند؛ هیچ داده‌ای پاک نشده است.",
                            ),
                            AppCallbacks(back = { backClicked = true }),
                        )
                    }
                }
            }
        }
        val pair = composeRule.onNodeWithText("این گوشی را جفت کن")
        val back = composeRule.onNodeWithText("برگرد")
        pair.assertIsDisplayed()
        // Pair button must not look dead-grey with empty fields: it
        // stays enabled and explains what is missing on tap.
        pair.assertIsEnabled()
        back.assertIsDisplayed()
        val rootBottom = composeRule.onRoot().getBoundsInRoot().bottom
        assertTrue("pair button cut off", pair.getBoundsInRoot().bottom <= rootBottom)
        assertTrue("back button cut off", back.getBoundsInRoot().bottom <= rootBottom)
        val out = File(System.getProperty("screenshot.dir") ?: "build/screenshots")
        out.mkdirs()
        composeRule.onRoot().captureRoboImage(
            File(out, "32-pairing-small-large-font.png")
        )
        pair.performClick()
        composeRule.onNodeWithText("اول آدرس سرور خانواده را بنویس.")
            .assertIsDisplayed()
        back.performClick()
        assertTrue(backClicked)
    }
}
