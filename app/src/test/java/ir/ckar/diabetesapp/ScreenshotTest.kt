package ir.ckar.diabetesapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import ir.ckar.diabetesapp.domain.JalaliDate
import ir.ckar.diabetesapp.platform.WidgetConfig
import ir.ckar.diabetesapp.platform.WidgetConfigContent
import ir.ckar.diabetesapp.platform.WidgetShortcut
import ir.ckar.diabetesapp.platform.WidgetSnapshot
import ir.ckar.diabetesapp.platform.widgetGlucoseLineFa
import ir.ckar.diabetesapp.ui.*
import ir.ckar.diabetesapp.ui.components.JalaliDatePickerDialog
import ir.ckar.diabetesapp.ui.screens.*
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every main screen, the accordion collapsed/expanded, large system
 * font, Jalali picker, widget (large/compact) and widget config.
 * Synthetic data only — no family name, no server, no real reading.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w412dp-h915dp-xhdpi")
class ScreenshotTest {
    @get:Rule val composeRule = createComposeRule()
    private val out = File(System.getProperty("screenshot.dir") ?: "build/screenshots")

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun shot(name: String, content: @Composable () -> Unit) {
        System.setProperty("roborazzi.test.record", "true")
        out.mkdirs()
        composeRule.setContent { DiabetesTheme { content() } }
        composeRule.onRoot().captureRoboImage(
            File(out, "$name.png"),
            roborazziOptions = com.github.takahirom.roborazzi.RoborazziOptions(
                taskType = com.github.takahirom.roborazzi.RoborazziTaskType.Record,
            ),
        )
    }

    private val migrationText =
        "دفتر و صف نسخه قبلی داخل حافظه وب‌ویو بوده و این نسخه نیتیو نمی‌تواند " +
            "آن را مستقیم بخواند؛ هیچ داده‌ای پاک نشده و سر جایش می‌ماند. " +
            "مسیر امن: اگر پیش از ارتقا فایل پشتیبان گرفته‌ای، همین حالا بازیابی کن؛ " +
            "وگرنه آدرس سرور را وارد کن تا دفتر از سرور بیاید. هشدار مهم: ثبت‌هایی " +
            "که در نسخه قبلی هنوز ارسال نشده بودند، نه در فایل پشتیبان هستند نه روی " +
            "سرور؛ پیش از هر ارتقای بعدی اول صف را خالی کن. توکن جفت‌سازی نسخه قبلی " +
            "خوانا است و نگه داشته شده؛ فقط آدرس سرور را مدیر باید دوباره وارد کند."

    private fun homeState() = HomeUiState(
        dateFa = "یکشنبه ۶ دی ۱۴۰۵",
        nextStep = NextStepUi.MealStart(
            MealKind.SNACK,
            "اول خوراکی را انتخاب کن؛ برنامه می‌گوید قند تازه لازم است یا نه.",
        ),
        lastGlucoseFa = "۱۱۶", lastGlucoseTimeFa = "۱۲:۳۰",
        lastRapidFa = "۱ واحد — ساعت ۱۲:۳۵",
        basalTodayFa = "ثبت شده — ساعت ۱۱:۰۰",
        dailyTipFa = "قبل تست قند، دست‌ها را بشور و کامل خشک کن تا عدد اشتباه نشود.",
    )

    @Test fun home() = shot("01-home") {
        DiabetesApp(AppUiState(home = homeState()), AppCallbacks())
    }

    @Test fun homeTransientNotice() {
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme {
                DiabetesApp(
                    AppUiState(home = homeState(), noticeFa = "همگام شد."),
                    AppCallbacks(),
                )
            }
        }
        composeRule.onNodeWithText("همگام شد.").assertExists()
        org.junit.Assert.assertTrue(composeRule.onAllNodesWithText("خواندم").fetchSemanticsNodes().size >= 1)
        org.junit.Assert.assertTrue(composeRule.onAllNodesWithText("دیدم").fetchSemanticsNodes().size >= 1)
        composeRule.onRoot().captureRoboImage(File(out, "01b-home-snackbar.png"))
    }

    @Test fun todayAccordions() {
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme {
                GlucoseScreen(
                    GlucoseUiState(
                        contextLabelFa = "قبل خواب",
                        todayGlucoseFa = listOf(
                            "ساعت ۰۹:۰۰ — قند ۱۱۸ (ناشتا / قبل صبحانه)",
                            "ساعت ۲۱:۳۰ — قند ۱۷۲ (دو ساعت بعد غذا)",
                        ),
                    ), { _, _, _, _ -> }, {},
                )
            }
        }
        composeRule.onNodeWithText("قندهای امروز (۲)").performClick()
        composeRule.onRoot().captureRoboImage(File(out, "01c-today-glucose.png"))
    }

    @Test fun todayInjections() = shot("01d-today-injections") {
        DoseResultScreen(
            DoseDecisionUi.Inject("۲", "اصلاحی مستقل طبق دستور پزشک."),
            false, { _, _ -> }, {}, {}, {}, {},
            todayInjectionsFa = listOf(
                "ساعت ۱۳:۰۰ — انسولین سریع ۵ واحد",
                "ساعت ۱۵:۰۵ — انسولین سریع ۱ واحد (اصلاحی)",
            ),
        )
    }

    @Test fun migrationCollapsed() = shot("02-migration-collapsed") {
        DiabetesApp(
            AppUiState(home = homeState(), migrationWarningFa = migrationText),
            AppCallbacks(),
        )
    }

    @Test fun migrationExpanded() {
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme {
                DiabetesApp(
                    AppUiState(home = homeState(), migrationWarningFa = migrationText),
                    AppCallbacks(),
                )
            }
        }
        composeRule.onNodeWithText("بیشتر بخوان").performClick()
composeRule.onRoot().captureRoboImage(File(out, "03-migration-expanded.png"))
    }

    @Test fun migrationLargeFont() = shot("04-migration-large-font") {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, fontScale = 1.6f)
        ) {
            DiabetesApp(
                AppUiState(home = homeState(), migrationWarningFa = migrationText),
                AppCallbacks(),
            )
        }
    }

    @Test fun homeLargeFont() = shot("05-home-large-font") {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, fontScale = 1.6f)
        ) {
            DiabetesApp(AppUiState(home = homeState()), AppCallbacks())
        }
    }

    @Test fun glucoseKetone() = shot("06-glucose-ketone") {
        GlucoseScreen(
            GlucoseUiState(
                contextLabelFa = "قند بالاست؛ اگر کتون چک کردی نتیجه‌اش را هم انتخاب کن.",
                showSymptoms = true,
                symptomOptionsFa = listOf("تب", "دل‌درد", "تهوع", "خواب‌آلودگی زیاد"),
                showKetone = true,
            ), { _, _, _, _ -> }, {},
        )
    }

    @Test fun mealFood() = shot("07-meal-food") {
        MealFoodScreen(
            MealUiState(
                meal = MealKind.SNACK,
                categoriesFa = listOf("خوراکی‌های من", "میوه", "لبنیات", "نان و برنج"),
                foods = listOf(
                    FoodUiItem("a", "بیسکویت کرم‌دار", "۲ عدد", "۱ واحد غذا", quantity = 1.0),
                    FoodUiItem("b", "خیار", "۱ عدد", "بدون واحد غذا"),
                    FoodUiItem("c", "خوراکی نمونه", "۱ بسته", null, unknownCarbs = true, quantity = 1.0),
                ),
                selectedSummaryFa = "بیسکویت کرم‌دار ×۱", canContinue = true,
            ), {}, {}, { _, _ -> }, {}, {},
        )
    }

    @Test fun needsFresh() = shot("08-needs-fresh") {
        MealGlucoseScreen(
            GlucoseNeedUi.NeedsFresh("این خوراکی کربوهیدرات دارد و قند تازه نداریم. اول قند را بگیر؛ عدد قبلی برای حساب استفاده نمی‌شود."),
            null, false, { _, _ -> }, {}, {}, {},
        )
    }

    @Test fun zeroCarb() = shot("09-zero-carb") {
        MealGlucoseScreen(
            GlucoseNeedUi.ZeroCarb("این خوراکی انسولین غذا نمی‌خواهد. اگر الان قند گرفتی می‌توانی عددش را ثبت کنی؛ در حساب غذا اعمال نمی‌شود."),
            null, false, { _, _ -> }, {}, {}, {},
        )
    }

    @Test fun inject() = shot("10-inject") {
        DoseResultScreen(
            DoseDecisionUi.Inject("۱", "برای این میان‌وعده ۱ واحد کافی است."),
            false, { _, _ -> }, {}, {}, {}, {},
        )
    }

    @Test fun noInject() = shot("11-no-inject") {
        DoseResultScreen(
            DoseDecisionUi.NoInject("این مقدار کم است و انسولین جدا نمی‌خواهد."),
            false, { _, _ -> }, {}, {}, {}, {},
        )
    }

    @Test fun ask() = shot("12-ask") {
        DoseResultScreen(
            DoseDecisionUi.Ask("کربوهیدرات این خوراکی معلوم نیست؛ صفر حسابش نمی‌کنیم.", "مدیر"),
            false, { _, _ -> }, {}, {}, {}, {},
        )
    }

    @Test fun pending() = shot("13-pending") {
        ConfirmPendingScreen("برای میان‌وعده ۱ واحد گفته شد. انسولین را زدی؟", false, { _, _ -> }, {}, {})
    }

    @Test fun hypo() = shot("14-hypo") {
        HypoScreen(
            HypoUiState(
                step = HypoUiState.Step.TREAT_AND_WAIT,
                instructionFa = "قند پایین است.",
                treatmentFa = "نصف لیوان آب‌میوه معمولی بده.",
                retestInMinutesFa = "۱۵ دقیقه",
            ), {}, {}, {}, {},
        )
    }

    @Test fun log() = shot("15-log") {
        DiabetesApp(
            AppUiState(
                destination = Destination.LOG,
                logEntries = listOf(
                    LogEntryUi("1", "میان‌وعده — ۱ واحد", "بیسکویت کرم‌دار", "۷ دی ۱۴۰۵ — ساعت ۱۲:۳۵", editable = true),
                    LogEntryUi("2", "قند ۱۱۶", "قبل میان‌وعده", "۷ دی ۱۴۰۵ — ساعت ۱۲:۳۰", editable = true),
                ),
            ), AppCallbacks(),
        )
    }

    @Test fun education() = shot("15b-education") {
        DiabetesApp(
            AppUiState(destination = Destination.EDUCATION),
            AppCallbacks(),
        )
    }

    @Test fun widgetGuide() = shot("15c-widget-guide") {
        DiabetesApp(
            AppUiState(destination = Destination.WIDGET_GUIDE),
            AppCallbacks(),
        )
    }

    @Test fun logEdit() = shot("16-log-edit") {
        LogEditScreen("قند ۱۱۶", "۱۱۶", null, "", false, { _, _, _ -> }, {})
    }

    @Test fun report() = shot("17-report") {
        ReportScreen(
            ReportUiState(
                rangeLabelFa = "۷ روز گذشته",
                summaryLinesFa = listOf(
                    "تعداد تست قند: ۲۸", "میانگین قند: ۱۵۴",
                    "در بازه ۷۰ تا ۱۸۰: ۷۲٪", "افت قند زیر ۷۰: ۰ بار",
                ),
            ), {}, {}, {}, {},
        )
    }

    @Test fun more() = shot("18-more") {
        DiabetesApp(AppUiState(destination = Destination.MORE), AppCallbacks())
    }

    @Test fun emergency() = shot("19-emergency") {
        EmergencyScreen(EmergencyUiState(), {}, {})
    }

    @Test fun managerPin() = shot("20-manager-pin") {
        ManagerPinScreen(ManagerUiState(), { _, _ -> }, {})
    }

    @Test fun managerMenu() = shot("21-manager-menu") {
        ManagerMenuScreen({}, {})
    }

    @Test fun doctorOrder() = shot("22-doctor-order") {
        DoctorOrderScreen(
            DoctorOrderUiState(
                coefficientFa = "۱٫۵", correctionThresholdFa = "۱۵۰",
                basalUnitsFa = "۲۱", basalTimeFa = "۱۱:۰۰",
                ruleFa = "هدف ۸۰ تا ۱۵۰؛ ضریب غذا و اصلاحی ۱٫۵؛ اصلاحی فقط بالای ۱۵۰ با فرمول (قند−۱۵۰)÷۱۰۰×ضریب، همراه انسولین همان غذا و بعد غذا. پایه ۲۱ واحد ساعت ۱۱:۰۰. ناشتای بالای ۱۵۰ دو روز پشت سر هم: پایه +۱؛ ناشتای زیر ۸۰: همان روز پایه −۱؛ قند دو ساعت بعد غذا بالای ۱۵۰ دو بار پشت سر هم: ضریب پلکانی ۱٫۵ ← ۱٫۷ ← ۲ ← ۲٫۲ ← ۲٫۵.",
                proposals = listOf(TitrationProposalUi(
                    "synthetic",
                    "قند دو ساعت بعد غذا دو بار پشت سر هم بالای ۱۵۰ بوده (۱۶۰ و ۱۸۰)؛ طبق دستور پزشک ضریب غذا و اصلاحی از ۱٫۵ به ۱٫۷ برسد.",
                )),
            ), { _, _, _, _, _ -> }, {}, {},
        )
    }

    @Test fun alarms() = shot("23-alarms") {
        AlarmsPermissionsScreen(
            PermissionsUiState(
                notificationsGranted = false,
                exactAlarmGranted = false,
                batteryUnrestricted = false,
            ), {}, {}, {}, {}, {},
        )
    }

    @Test fun pairing() = shot("24-pairing") {
        PairingScreen(PairingUiState(connected = false), { _, _, _, _ -> }, {}, {}, {})
    }

    @Test fun analysis() = shot("25-analysis") {
        AnalysisScreen(
            AnalysisUiState(statusFa = "درخواست تحلیل ثبت نشده است.", resultFa = null),
            {}, {},
        )
    }

    @Test fun backup() = shot("26-backup") {
        BackupScreen(null, false, {}, {}, {})
    }

    @Test fun basal() = shot("27-basal") {
        BasalScreen(
            "دستور پزشک برای انسولین پایه هنوز در تنظیمات مدیر وارد نشده است. اول مدیر آن را وارد کند.",
            false, {}, {}, basalSet = false,
        )
    }

    @Test fun jalaliPicker() {
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme {
                JalaliDatePickerDialog(JalaliDate(1405, 10, 6), {}, {})
            }
        }
        // Dialog lives in its own window: capture the activity.
        composeRule.onNode(isDialog()).captureRoboImage(File(out, "28-jalali-picker.png"))
    }

    @Test fun correctionMergeWithFood() = shot("32-correction-merge") {
        DoseResultScreen(
            DoseDecisionUi.Inject(
                "۱",
                "قند دو ساعت بعد صبحانه ۲۵۰ و بالای ۱۵۰ است. حساب اصلاحی: " +
                    "(۲۵۰−۱۵۰)÷۱۰۰×۱٫۵ = ۱٫۵ واحد؛ بعد از گرد کردن ۱ واحد. " +
                    "گرد کردن به نزدیک‌ترین واحد است (دستور پزشک). فقط همین یک اصلاحی را " +
                    "بزن و «زدم» را ثبت کن؛ دوباره پشت سر هم نزن.",
                summaryFa = "قند ۲۵۰ بالاست. اصلاحی ۱ واحد بزن.",
                canMergeWithFood = true,
            ),
            false, { _, _ -> }, {}, {}, {}, {},
        )
    }

    @Test fun ketoneNoStrip() {
        out.mkdirs()
        composeRule.setContent {
            DiabetesTheme {
                GlucoseScreen(
                    GlucoseUiState(showKetone = true),
                    { _, _, _, _ -> }, {},
                )
            }
        }
        composeRule.onNodeWithText("نوار ندارم").performClick()
        composeRule.onNodeWithText("نوار نداری؛ این کار را بکن")
            .assertExists()
        composeRule.onRoot().captureRoboImage(
            File(out, "33-ketone-no-strip.png"))
    }

    @Test fun homeCoefficientWatch() = shot("34-home-coefficient-watch") {
        DiabetesApp(
            AppUiState(home = homeState().copy(
                titrationFa = "اگر وعده بعد هم بالا ماند، مدیر مقدار انسولین غذا را بررسی می‌کند.",
                titrationSummaryFa = "دو نوبت قند دو ساعت بعد غذا بالا بوده.",
                titrationTitleFa = "مقدار انسولین؛ زیر نظر",
                glucoseAdviceFa = ir.ckar.diabetesapp.domain
                    .KETONE_NO_STRIP_DETAIL_FA,
                glucoseAdviceSummaryFa = "کتون را تست کن. نوار داری؟",
                ketonePrompt = true,
            )),
            AppCallbacks(),
        )
    }

    @Test fun widgetConfig() = shot("29-widget-config") {
        WidgetConfigContent(WidgetConfig(), {})
    }

    @Test fun widgetLarge() = widgetShot(
        "30-widget-large", R.layout.widget_next_step, 360, 190, large = true,
    )

    @Test fun widgetSmall() = widgetShot(
        "31-widget-small", R.layout.widget_next_step_small, 180, 170, large = false,
    )

    /** Renders the real RemoteViews layout with synthetic data. */
    private fun widgetShot(
        name: String, layoutRes: Int, widthDp: Int, heightDp: Int, large: Boolean,
    ) {
        out.mkdirs()
        val context = RuntimeEnvironment.getApplication()
        val snapshot = WidgetSnapshot(
            dateFa = "یکشنبه ۶ دی ۱۴۰۵",
            nextStepTitleFa = "وقت میان‌وعده است",
            nextStepDetailFa = "اول خوراکی را انتخاب کن.",
            lastGlucoseFa = "۱۱۶ — ساعت ۱۲:۳۰",
            nextBasalFa = "فردا ساعت ۱۱:۰۰",
            syncFa = "همگام شد — ۶ دی ساعت ۱۲:۴۰",
        )
        val parent = FrameLayout(context)
        val view = LayoutInflater.from(context).inflate(layoutRes, parent, false)
        fun text(id: Int, value: String) {
            view.findViewById<TextView>(id)?.text = value
        }
        text(R.id.widget_title, snapshot.nextStepTitleFa)
        text(R.id.widget_detail, snapshot.nextStepDetailFa)
        if (large) {
            text(R.id.widget_date, snapshot.dateFa)
            text(R.id.widget_sync, snapshot.syncFa)
            // Default config: glucose hidden on the home screen.
            text(R.id.widget_glucose, widgetGlucoseLineFa(snapshot, WidgetConfig()))
            text(R.id.widget_basal, "پایه بعدی: ${snapshot.nextBasalFa}")
            text(R.id.widget_btn_shortcut_label, WidgetShortcut.BASAL.labelFa)
        }
        val density = context.resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        val h = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(out, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun phase2HomeShortNextStep() = shot("p2-01-home") {
        DiabetesApp(
            AppUiState(
                home = homeState().copy(
                    nextStep = NextStepUi.DueNow(
                        titleFa = "وقت انسولین پایه است",
                        detailFa = "۲۱ واحد پایه ساعت ۱۱:۰۰ طبق دستور پزشک.",
                        actionLabelFa = "ثبت انسولین پایه",
                        target = Destination.BASAL,
                        summaryFa = "انسولین پایه را بزن و همین‌جا ثبت کن.",
                    ),
                ),
            ),
            AppCallbacks(),
        )
    }

    @Test fun phase2FoodMealChips() = shot("p2-02-food-chips") {
        MealFoodScreen(
            state = MealUiState(
                meal = MealKind.LUNCH,
                categoriesFa = listOf("نان و برنج", "میوه"),
                foods = listOf(
                    FoodUiItem("f1", "برنج پخته نمونه", "۱ کفگیر", "۱٫۵ واحد غذا", quantity = 1.0),
                    FoodUiItem("f2", "ماست نمونه", "۱ کاسه کوچک", "۰٫۵ واحد غذا", quantity = 0.0),
                ),
                selectedSummaryFa = "برنج پخته نمونه × ۱ — جمع ۱٫۵ واحد غذا",
                canContinue = true,
            ),
            onSearch = {}, onCategory = {}, onQuantityChange = { _, _ -> },
            onContinue = {}, onBack = {}, onSelectMeal = {},
        )
    }

    @Test fun phase2ResultWarningAndInlineError() = shot("p2-03-result-inline-error") {
        DoseResultScreen(
            decision = DoseDecisionUi.Inject(
                unitsFa = "۴",
                reasonFa = "محاسبه کامل داخل بخش بیشتر بخوان.",
                warningsFa = listOf(
                    "قند بالای ۲۵۰ است؛ کتون ادرار را چک کن. اگر نوار نداری، آب کافی بده و علائم خطر را بررسی کن.",
                ),
            ),
            saving = false,
            onInjected = { _, _ -> }, onNotInjected = {}, onSaveNoInsulin = {},
            onAskDone = {}, onRecheck = {},
            inlineNoticeFa = "اول تیک «هشدارها را خواندم» را بزن.",
        )
    }

    @Test fun phase2HypoRetestEmpty() = shot("p2-04-hypo-retest") {
        HypoScreen(
            state = HypoUiState(
                step = HypoUiState.Step.RETEST,
                instructionFa = "وقت تست دوباره است.",
            ),
            onSubmitGlucose = {}, onTreatmentGiven = {},
            onCloseWithoutSaving = {}, onDoneHome = {},
        )
    }

    @Test fun phase2ManagerPinNew() = shot("p2-05-manager-pin-new") {
        ManagerPinScreen(
            state = ManagerUiState(pinIsNew = true),
            onUnlock = { _, _ -> }, onBack = {},
        )
    }

    @Test fun phase2SyncFailedItems() = shot("p2-06-sync-failed") {
        PairingScreen(
            state = PairingUiState(
                connected = true,
                deviceNameFa = "گوشی نمونه",
                lastSyncFa = "دیروز — ساعت ۲۱:۰۰",
                failedItems = listOf(
                    FailedSyncItemUi(
                        id = "f1",
                        titleFa = "ثبت قند",
                        timeFa = "۶ دی — ساعت ۱۲:۱۵",
                        reasonFa = "سرور موقتاً پاسخ نداد؛ می‌توانی دوباره تلاش کنی.",
                    ),
                ),
            ),
            onPair = { _, _, _, _ -> }, onSyncNow = {}, onDisconnect = {}, onBack = {},
        )
    }

    @Test fun phase2EmergencyEdit() = shot("p2-07-emergency-edit") {
        EmergencyEditScreen(
            state = EmergencyEditUiState(
                doctorName = "دکتر نمونه",
                doctorPhone = "0210000000",
                parentPhone = "09120000000",
                hospital = "بیمارستان نمونه",
                notes = "فقط برای نمونه تصویری",
            ),
            saving = false,
            onSave = { _, _, _, _, _ -> }, onBack = {},
        )
    }

    @Test fun phase2AlarmTimes() = shot("p2-08-alarm-times") {
        AlarmTimesScreen(
            state = AlarmTimesUiState(
                fastingTime = "07:00",
                beforeLunchTime = "12:30",
                beforeSnackTime = "16:30",
                beforeDinnerTime = "19:00",
                bedtimeTime = "22:00",
                nightTime = "03:00",
                repeatMinutesFa = "۱۵",
            ),
            saving = false,
            onSave = {}, onBack = {},
        )
    }

    @Test fun phase3HomeContextualTip() = shot("p3-01-home-tip") {
        DiabetesApp(
            AppUiState(
                home = homeState().copy(
                    dailyTipFa = ir.ckar.diabetesapp.domain.contextualTipFa(
                        0,
                        ir.ckar.diabetesapp.domain.DailyTipContext(hadHypoRecently = true),
                    ),
                    ketonePrompt = true,
                    glucoseAdviceFa = "قند بالاست؛ اگر نوار کتون داری چک کن.",
                    glucoseAdviceSummaryFa = "قند بالاست. کتون را چک کن.",
                ),
            ),
            AppCallbacks(),
        )
    }

    @Test fun phase3ResultLearningNote() = shot("p3-02-result-learning") {
        DoseResultScreen(
            decision = DoseDecisionUi.Inject(
                unitsFa = "۳",
                reasonFa = "محاسبه کامل داخل بخش بیشتر بخوان.",
                summaryFa = "بعد غذا ۳ واحد بزن.",
                learningNoteFa = ir.ckar.diabetesapp.domain.formatLearningNoteFa(
                    ir.ckar.diabetesapp.domain.LearningSuggestion(
                        id = "coef-up-lunch",
                        textFa = "",
                        evidenceFa = "",
                        confidence = ir.ckar.diabetesapp.domain.Confidence.MEDIUM,
                        sampleCount = 4,
                        patternCount = 3,
                    ),
                ),
            ),
            saving = false,
            onInjected = { _, _ -> }, onNotInjected = {},
            onSaveNoInsulin = {}, onAskDone = {}, onRecheck = {},
        )
    }

    @Test fun phase3EducationProgress() = shot("p3-03-education") {
        EducationScreen(
            state = EducationUiState(
                readIds = setOf("hypo", "wash-hands"),
                highlightedLessonId = "ketone-sick",
            ),
            onMarkRead = {},
            onBack = {},
        )
    }

    @Test fun phase3HypoLessonLink() = shot("p3-04-hypo-link") {
        HypoScreen(
            state = HypoUiState(
                step = HypoUiState.Step.ENTER_GLUCOSE,
                instructionFa = "نشانه افت دارد؛ اول قند را بگیر.",
            ),
            onSubmitGlucose = {}, onTreatmentGiven = {},
            onCloseWithoutSaving = {}, onDoneHome = {},
            onOpenLesson = {},
        )
    }

    @Test fun phase3ManagerAnalysisConsent() = shot("p3-05-analysis-consent") {
        AnalysisScreen(
            state = AnalysisUiState(
                aiEnabled = true,
                aiConsentAtFa = "۷ دی ۱۴۰۵",
                statusFa = "تحلیل آماده است.",
                resultFa = "خلاصه نمونه ناشناس ۳۰ روز اخیر: الگوی قند بعد ناهار پایدارتر شده است. فقط برای مشورت با پزشک.",
            ),
            onRequest = {},
            onToggleAiEnabled = {},
            onRevokeAndClear = {},
            onBack = {},
        )
    }

    @Test fun phase3HomeSyncJargonFree() = shot("p3-06-home-sync-plain") {
        DiabetesApp(
            AppUiState(
                home = homeState().copy(
                    syncWarningFa = "۱ ثبت هنوز روی سرور ذخیره نشده. از تنظیمات مدیر دوباره تلاش کن.",
                    titrationTitleFa = "انسولین سریع‌اثر بیشتر می‌شود",
                    titrationSummaryFa = "قند بعد غذا چند بار بالا بوده؛ مقدار انسولین سریع از ۲٫۰ به ۲٫۲ می‌شود.",
                    titrationFa = "برنامه طبق دستور پزشک خودش این تغییر را اعمال می‌کند و خبر می‌دهد.",
                    titrationNeedsManager = false,
                ),
            ),
            AppCallbacks(),
        )
    }

    @Test fun phase4ManagerRoutineLearning() = shot("p4-01-routine-manager") {
        AlarmTimesScreen(
            state = AlarmTimesUiState(
                fastingTime = "09:00",
                beforeLunchTime = "12:30",
                beforeSnackTime = "16:30",
                beforeDinnerTime = "19:00",
                bedtimeTime = "22:00",
                nightTime = "03:00",
                repeatMinutesFa = "۲۰",
                routineLearningEnabled = true,
                pinnedRoutineEvents = setOf("night"),
                routineDayTypeFa = "پنج‌شنبه و جمعه",
                routineSlots = listOf(
                    RoutineSlotUi(
                        eventWire = "fasting",
                        labelFa = "قند ناشتا",
                        managerTime = "09:00",
                        appliedTime = "09:15",
                        sourceFa = "یادگرفته‌شده (آخر هفته)",
                        stabilityFa = "ثابت",
                        sampleCount = 6,
                        weekdaySummaryFa = "روز عادی: ۰۹:۰۵ (۱۲ ثبت، ثابت)",
                        weekendSummaryFa = "پنج‌شنبه و جمعه: ۰۹:۴۵ (۶ ثبت، ثابت)",
                        excludedSickDays = 1,
                        pinned = false,
                        usesLearnedTime = true,
                    ),
                    RoutineSlotUi(
                        eventWire = "beforeLunch",
                        labelFa = "ناهار",
                        managerTime = "12:30",
                        appliedTime = "12:45",
                        sourceFa = "یادگرفته‌شده (پشتیبان روز عادی)",
                        stabilityFa = "نسبتاً ثابت",
                        sampleCount = 9,
                        weekdaySummaryFa = "روز عادی: ۱۳:۰۰ (۹ ثبت، نسبتاً ثابت)",
                        weekendSummaryFa = "پنج‌شنبه و جمعه: داده کافی نیست (۲ از ۴)",
                        excludedSickDays = 0,
                        pinned = false,
                        usesLearnedTime = true,
                    ),
                    RoutineSlotUi(
                        eventWire = "night",
                        labelFa = "چک شب",
                        managerTime = "03:00",
                        appliedTime = "03:00",
                        sourceFa = "قفل دستی",
                        stabilityFa = "ثابت",
                        sampleCount = 10,
                        weekdaySummaryFa = "روز عادی: ۰۳:۰۰ (۱۰ ثبت، ثابت)",
                        weekendSummaryFa = "پنج‌شنبه و جمعه: ۰۳:۰۵ (۴ ثبت، ثابت)",
                        excludedSickDays = 0,
                        pinned = true,
                        usesLearnedTime = false,
                    ),
                ),
            ),
            saving = false,
            onSave = {},
            onBack = {},
        )
    }

    @Test fun phase5MealGuidanceAndManualTime() = shot("p5-01-meal-guidance-time") {
        MealFoodScreen(
            state = MealUiState(
                meal = MealKind.SNACK,
                categoriesFa = listOf("میوه و سبزی", "لبنیات", "تنقلات"),
                foods = listOf(
                    FoodUiItem("f1", "بیسکویت نمونه", "۲ عدد", "۱ واحد غذا", quantity = 1.0),
                    FoodUiItem("f2", "خیار و پنیر", "۱ سهم", "بدون واحد غذا"),
                ),
                selectedSummaryFa = "بیسکویت نمونه × ۱ — جمع ۱ واحد غذا",
                canContinue = true,
                nowTimeHhMm = "16:10",
                manualTimeHhMm = "15:45",
                guidance = MealGuidanceUi(
                    titleFa = "پیشنهاد برای این میان‌وعده",
                    messageFa = "قند هنوز بالاست. خوراکی شیرین قند را بالاتر نگه می‌دارد.",
                    suggestionFa = "گزینه کم‌کربوهیدرات: خیار، پنیر، تخم‌مرغ، ماست ساده یا مغزها.",
                    isLowSafety = false,
                ),
            ),
            onSearch = {}, onCategory = {}, onQuantityChange = { _, _ -> },
            onContinue = {}, onBack = {}, onSelectMeal = {},
            onManualTimeChanged = {},
        )
    }

    @Test fun phase5HomeFamilyMessage() = shot("p5-02-home-family-msg") {
        DiabetesApp(
            AppUiState(
                home = homeState().copy(
                    familyMessage = FamilyMessageUi(
                        id = "m1",
                        targetLabelFa = "مادر",
                        bodyFa = "قند را الان چک کن.",
                        timeFa = "۱۵:۱۰",
                        receiptFa = "در انتظار دیدن",
                        seen = false,
                        senderLabelFa = "مدیر",
                    ),
                ),
            ),
            AppCallbacks(),
        )
    }

    @Test fun phase5ManagerFamilyMessages() = shot("p5-03-manager-family-msgs") {
        FamilyMessagesScreen(
            state = FamilyMessagesUiState(
                deviceRoleWire = "father",
                targetRoleWire = "mother",
                draftFa = "قند دو ساعت بعد ناهار را بفرست.",
                messages = listOf(
                    FamilyMessageUi(
                        id = "m1",
                        targetLabelFa = "مادر",
                        bodyFa = "قند را چک کن.",
                        timeFa = "۱۴:۲۰",
                        receiptFa = "دیده شد (۱۴:۲۲)",
                        seen = true,
                    ),
                    FamilyMessageUi(
                        id = "m2",
                        targetLabelFa = "کودک",
                        bodyFa = "قبل ورزش آب بخور.",
                        timeFa = "۱۵:۰۰",
                        receiptFa = "در انتظار دیدن",
                        seen = false,
                    ),
                ),
            ),
            saving = false,
            onSetDeviceRole = {},
            onSendMessage = { _, _, _ -> },
            onBack = {},
        )
    }

    @Test fun phase5BasalScheduledTime() = shot("p5-04-basal-scheduled-time") {
        BasalScreen(
            detailFa = "۲۱ واحد انسولین پایه ساعت ۱۱:۰۰ طبق دستور پزشک.",
            saving = false,
            onRecord = {},
            onBack = {},
            basalSet = true,
            scheduledTime = "11:00",
            onRecordWithTime = { _, _, _ -> },
        )
    }

    @Test fun phase6MotherGuide() = shot("p6-01-mother-guide") {
        MotherGuideScreen(onBack = {})
    }

    @Test fun phase6ManagerGuide() = shot("p6-02-manager-guide") {
        ManagerGuideScreen(onBack = {})
    }

    @Test fun phase6HomeTitrationPlain() = shot("p6-03-home-titration-plain") {
        DiabetesApp(
            AppUiState(
                home = homeState().copy(
                    titrationTitleFa = "انسولین سریع‌اثر بیشتر می‌شود",
                    titrationSummaryFa = "قند بعد غذا چند بار بالا بوده؛ مقدار انسولین سریع از ۲٫۰ به ۲٫۲ می‌شود.",
                    titrationFa = "برنامه طبق دستور پزشک خودش این تغییر را اعمال می‌کند و خبر می‌دهد؛ از وعده بعد با مقدار تازه حساب می‌شود.",
                    titrationNeedsManager = false,
                ),
            ),
            AppCallbacks(),
        )
    }

    @Test fun phase6DoseMergedMainMeal() = shot("p6-04-dose-merged-lunch") {
        DoseResultScreen(
            decision = DoseDecisionUi.Inject(
                unitsFa = "۵",
                reasonFa = "غذا و اصلاحی با هم حساب شد؛ اصلاحی جدا نزن، فقط همین یک تزریق. حساب: غذا ۴٫۵ واحد + اصلاحی ۱٫۰۵ واحد برای قند ۲۲۰؛ جمع خام ۵٫۵۵ واحد و بعد از گرد کردن ۵ واحد.",
                summaryFa = "غذا و اصلاحی با هم حساب شد؛ اصلاحی جدا نزن، فقط همین یک تزریق.",
            ),
            saving = false,
            onInjected = { _, _ -> }, onNotInjected = {}, onSaveNoInsulin = {},
            onAskDone = {}, onRecheck = {},
        )
    }
}
