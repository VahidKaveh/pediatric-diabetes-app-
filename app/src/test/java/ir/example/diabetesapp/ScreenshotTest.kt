package ir.example.diabetesapp

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import ir.example.diabetesapp.ui.*
import ir.example.diabetesapp.ui.screens.*
import ir.example.diabetesapp.ui.theme.DiabetesTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class ScreenshotTest {
    @get:Rule val composeRule = createComposeRule()
    private val out = File(System.getProperty("screenshot.dir") ?: "build/screenshots")

    private fun shot(name: String, content: @Composable () -> Unit) {
        out.mkdirs()
        composeRule.setContent { DiabetesTheme { content() } }
        composeRule.onRoot().captureRoboImage(File(out, "$name.png"))
    }

    @Test fun home() = shot("01-home") {
        HomeScreen(HomeUiState(dateFa = "نمونه — یکشنبه ۶ دی", nextStep = NextStepUi.MealStart(MealKind.SNACK, "اول خوراکی را انتخاب کن؛ برنامه می‌گوید قند تازه لازم است یا نه."), lastGlucoseFa = "۱۱۶", lastGlucoseTimeFa = "۱۲:۳۰", lastRapidFa = "۱ واحد — ساعت ۱۲:۳۵", basalTodayFa = "ثبت شده — ساعت ۱۱:۰۰"), {}, {})
    }
    @Test fun glucoseKetone() = shot("02-glucose-ketone") {
        GlucoseScreen(GlucoseUiState(contextLabelFa = "قند بالاست؛ اگر کتون چک کردی نتیجه‌اش را هم انتخاب کن.", showSymptoms = true, symptomOptionsFa = listOf("تب", "دل‌درد", "تهوع", "خواب‌آلودگی زیاد"), showKetone = true), { _, _, _ -> }, {})
    }
    @Test fun mealFood() = shot("03-meal-food") {
        MealFoodScreen(MealUiState(meal = MealKind.SNACK, categoriesFa = listOf("خوراکی‌های من", "میوه", "لبنیات", "نان و برنج"), foods = listOf(FoodUiItem("a", "بیسکویت کرم‌دار", "۲ عدد", "۱ واحد غذا", quantity = 1.0), FoodUiItem("b", "خیار", "۱ عدد", "بدون واحد غذا"), FoodUiItem("c", "خوراکی نمونه", "۱ بسته", null, unknownCarbs = true, quantity = 1.0)), selectedSummaryFa = "بیسکویت کرم‌دار ×۱", canContinue = true), {}, {}, { _, _ -> }, {}, {})
    }
    @Test fun needsFresh() = shot("04-needs-fresh") {
        MealGlucoseScreen(GlucoseNeedUi.NeedsFresh("این خوراکی کربوهیدرات دارد و قند تازه نداریم. اول قند را بگیر؛ عدد قبلی برای حساب استفاده نمی‌شود."), null, false, {}, {}, {}, {})
    }
    @Test fun zeroCarb() = shot("05-zero-carb") {
        MealGlucoseScreen(GlucoseNeedUi.ZeroCarb("این خوراکی انسولین غذا نمی‌خواهد. اگر الان قند گرفتی می‌توانی عددش را ثبت کنی؛ در حساب غذا اعمال نمی‌شود."), null, false, {}, {}, {}, {})
    }
    @Test fun inject() = shot("06-inject") {
        DoseResultScreen(DoseDecisionUi.Inject("۱", "برای این میان‌وعده ۱ واحد کافی است."), false, {}, {}, {}, {}, {})
    }
    @Test fun noInject() = shot("07-no-inject") {
        DoseResultScreen(DoseDecisionUi.NoInject("این مقدار کم است و انسولین جدا نمی‌خواهد."), false, {}, {}, {}, {}, {})
    }
    @Test fun ask() = shot("08-ask") {
        DoseResultScreen(DoseDecisionUi.Ask("کربوهیدرات این خوراکی معلوم نیست؛ صفر حسابش نمی‌کنیم.", "مدیر"), false, {}, {}, {}, {}, {})
    }
    @Test fun pending() = shot("09-pending") {
        ConfirmPendingScreen("برای میان‌وعده ۱ واحد گفته شد. انسولین را زدی؟", false, {}, {}, {})
    }
    @Test fun hypo() = shot("10-hypo") {
        HypoScreen(HypoUiState(step = HypoUiState.Step.TREAT_AND_WAIT, instructionFa = "قند پایین است.", treatmentFa = "نصف لیوان آب‌میوه معمولی بده.", retestInMinutesFa = "۱۵ دقیقه"), {}, {}, {}, {})
    }
    @Test fun log() = shot("11-log") {
        LogScreen(listOf(LogEntryUi("1", "میان‌وعده", "بیسکویت کرم‌دار — ۱ واحد انسولین", "۱۲:۳۵", editable = true), LogEntryUi("2", "قند", "۱۱۶", "۱۲:۳۰", editable = true)), false, {}, {}, {}, false)
    }
    @Test fun report() = shot("12-report") {
        ReportScreen(ReportUiState(rangeLabelFa = "۷ روز گذشته", summaryLinesFa = listOf("تعداد قندها: ۲۸", "میانگین قند: ۱۵۴", "در بازه ۷۰ تا ۱۸۰: ۷۲٪", "افت قند زیر ۷۰: ۰ بار")), {}, {}, {}, {})
    }
    @Test fun managerPin() = shot("13-manager-pin") {
        ManagerPinScreen(ManagerUiState(), {}, {})
    }
    @Test fun doctorOrder() = shot("14-doctor-order") {
        DoctorOrderScreen(DoctorOrderUiState(coefficientFa = "۱٫۰", correctionThresholdFa = "۱۵۰", basalUnitsFa = "", basalTimeFa = "۱۱:۰۰"), { _, _, _, _, _ -> }, {})
    }
    @Test fun pairing() = shot("15-pairing") {
        PairingScreen(PairingUiState(connected = false), { _, _, _ -> }, {}, {}, {})
    }
    @Test fun analysis() = shot("16-analysis") {
        AnalysisScreen(AnalysisUiState(statusFa = "درخواست تحلیل ثبت نشده است.", resultFa = null), {}, {})
    }
    @Test fun basal() = shot("17-basal") {
        BasalScreen("دستور پزشک برای انسولین پایه هنوز در تنظیمات مدیر وارد نشده است. اول مدیر آن را وارد کند.", false, {}, {}, basalSet = false)
    }
}
