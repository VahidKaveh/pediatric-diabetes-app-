package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.HomeUiState
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.NextStepUi
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/**
 * Home = «قدم بعدی» only. Urgent states (hypo in progress, pending
 * insulin confirmation) replace the next-step card; they never stack
 * under it, so the mother always sees exactly one thing to do. The
 * one main action is pinned in the sticky bottom bar; the page
 * itself scrolls.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    onNavigate: (Destination) -> Unit,
    onStartMeal: (MealKind) -> Unit,
    // False while the migration actions own the sticky bar, so the
    // mother never faces two competing primary buttons.
    showMainAction: Boolean = true,
    onBedtimeSoon: () -> Unit = {},
    onDismissGlucoseAdvice: () -> Unit = {},
    onDismissDailyTip: () -> Unit = {},
    onKetoneNoStrip: () -> Unit = {},
) {
    Page(
        bottomBar = if (!showMainAction) null else {
            {
            when {
                state.hypoInProgress -> BigButton(
                    "ادامه افت قند", danger = true, iconRes = R.drawable.ic_warning,
                ) { onNavigate(Destination.HYPO) }
                state.pendingConfirmFa != null -> BigButton(
                    "بگو زدم یا نزدم", iconRes = R.drawable.ic_check_circle,
                ) { onNavigate(Destination.CONFIRM_PENDING) }
                state.nextStep is NextStepUi.DueNow -> {
                    val step = state.nextStep
                    BigButton(step.actionLabelFa, iconRes = R.drawable.ic_clock) {
                        onNavigate(step.target)
                    }
                }
                state.nextStep is NextStepUi.MealStart -> {
                    val step = state.nextStep
                    BigButton(
                        if (step.meal == MealKind.SNACK) "شروع میان‌وعده"
                        else "شروع غذا و انسولین",
                        iconRes = R.drawable.ic_food,
                    ) { onStartMeal(step.meal) }
                }
                else -> Unit
            }
            }
        },
    ) {
        if (state.dateFa.isNotBlank()) {
            Text(
                state.dateFa,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when {
            state.hypoInProgress -> InfoCard(
                "افت قند ناتمام است. اول همین را تمام کن.",
                Tone.DANGER, titleFa = "ادامه افت قند", alwaysExpanded = true,
            )
            state.pendingConfirmFa != null -> InfoCard(
                state.pendingConfirmFa, Tone.WARN, titleFa = "انسولین را زدی؟",
            )
            else -> NextStepCard(state.nextStep)
        }

        state.syncWarningFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "همگام‌سازی",
                alwaysExpanded = true)
        }
        state.injectionWarningFa?.let {
            InfoCard(it, Tone.DANGER, titleFa = "هشدار فاصلهٔ تزریق",
                alwaysExpanded = true)
        }
        state.titrationFa?.let {
            InfoCard(it, Tone.WARN, titleFa = state.titrationTitleFa,
                summaryFa = state.titrationSummaryFa)
            if (state.titrationNeedsManager) {
                SecondaryButton("بررسی و تأیید مدیر", iconRes = R.drawable.ic_settings) {
                    onNavigate(Destination.DOCTOR_ORDER)
                }
            }
        }
        state.alarmWarningFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "آلارم‌ها", summaryFa = "یک اجازه آلارم کامل نیست؛ روی «بیشتر بخوان» بزن.")
        }
        if (!state.hypoInProgress && state.pendingConfirmFa == null &&
            state.basalReturnFa == null && state.glucoseAdviceFa == null
        ) {
            state.dailyTipFa?.let {
                InfoCard(it, Tone.PLAIN, titleFa = "نکته امروز", alwaysExpanded = true)
                SecondaryButton("خواندم") { onDismissDailyTip() }
            }
        }
        state.basalReturnFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "برگرداندن انسولین پایه",
                alwaysExpanded = true)
            SecondaryButton("تنظیمات مدیر", iconRes = R.drawable.ic_settings) {
                onNavigate(Destination.DOCTOR_ORDER)
            }
        }
        state.glucoseAdviceFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "توجه قند",
                summaryFa = state.glucoseAdviceSummaryFa)
            if (state.ketonePrompt) {
                SecondaryButton("نوار ندارم") { onKetoneNoStrip() }
            }
            SecondaryButton("خواندم، ببند") { onDismissGlucoseAdvice() }
        }

        // Quiet summary: information only, no second decision.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
        ) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SummaryRow(
                    "آخرین قند",
                    state.lastGlucoseFa?.let { v ->
                        state.lastGlucoseTimeFa?.let { "$v — ساعت $it" } ?: v
                    } ?: "هنوز ثبت نشده",
                )
                SummaryRow("آخرین انسولین سریع", state.lastRapidFa ?: "هنوز ثبت نشده")
                SummaryRow("انسولین پایه امروز", state.basalTodayFa ?: "هنوز ثبت نشده")
            }
        }

        SecondaryButton("ثبت قند", iconRes = R.drawable.ic_droplet) {
            onNavigate(Destination.GLUCOSE)
        }
        SecondaryButton("غذا و میان‌وعده", iconRes = R.drawable.ic_snack) {
            onStartMeal(MealKind.SNACK)
        }
        SecondaryButton("نشانه افت دارد", iconRes = R.drawable.ic_warning) {
            onNavigate(Destination.HYPO)
        }
        SecondaryButton("به‌زودی می‌خوابد", iconRes = R.drawable.ic_clock) {
            onBedtimeSoon()
        }
    }
}

@Composable
private fun SummaryRow(labelFa: String, valueFa: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            labelFa,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(valueFa, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NextStepCard(step: NextStepUi) {
    when (step) {
        is NextStepUi.DueNow -> InfoCard(step.detailFa, Tone.ACCENT, titleFa = step.titleFa)
        is NextStepUi.MealStart -> {
            val title = if (step.meal == MealKind.SNACK) "وقت میان‌وعده است"
            else "وقت ${step.meal.labelFa} است"
            InfoCard(step.detailFa, Tone.ACCENT, titleFa = title)
        }
        is NextStepUi.Future -> InfoCard(
            "قدم بعدی: ${step.titleFa} — ساعت ${step.timeFa}" +
                "${if (step.tomorrow) " فردا" else ""}. تا آن وقت کاری لازم نیست.",
            Tone.GOOD, titleFa = "قدم بعدی",
        )
        NextStepUi.AllDone -> InfoCard(
            "همه‌چیز انجام شده. خیالت راحت.", Tone.GOOD, titleFa = "قدم بعدی",
        )
        NextStepUi.Loading -> InfoCard(
            "در حال خواندن دفتر…", Tone.PLAIN, titleFa = "قدم بعدی",
        )
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun HomePreview() {
    DiabetesTheme {
        HomeScreen(
            state = HomeUiState(
                dateFa = "نمونه — یکشنبه",
                nextStep = NextStepUi.MealStart(
                    MealKind.SNACK,
                    "اول خوراکی را انتخاب کن؛ برنامه می‌گوید قند تازه لازم است یا نه.",
                ),
                lastGlucoseFa = "۱۱۶", lastGlucoseTimeFa = "۱۲:۳۰",
            ),
            onNavigate = {}, onStartMeal = {},
        )
    }
}
