package ir.example.diabetesapp.ui.screens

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
import ir.example.diabetesapp.ui.Destination
import ir.example.diabetesapp.ui.HomeUiState
import ir.example.diabetesapp.ui.MealKind
import ir.example.diabetesapp.ui.NextStepUi
import ir.example.diabetesapp.ui.components.BigButton
import ir.example.diabetesapp.ui.components.InfoCard
import ir.example.diabetesapp.ui.components.Page
import ir.example.diabetesapp.ui.components.SecondaryButton
import ir.example.diabetesapp.ui.components.Tone
import ir.example.diabetesapp.ui.theme.DiabetesTheme

/**
 * Home = «قدم بعدی» only. Urgent states (hypo in progress, pending
 * insulin confirmation) replace the next-step card; they never stack
 * under it, so the mother always sees exactly one thing to do.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    onNavigate: (Destination) -> Unit,
    onStartMeal: (MealKind) -> Unit,
) {
    Page {
        if (state.dateFa.isNotBlank()) {
            Text(state.dateFa, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        when {
            state.hypoInProgress -> {
                InfoCard("افت قند ناتمام است. اول همین را تمام کن.", Tone.DANGER, titleFa = "ادامه افت قند")
                BigButton("ادامه افت قند", danger = true) { onNavigate(Destination.HYPO) }
            }
            state.pendingConfirmFa != null -> {
                InfoCard(state.pendingConfirmFa, Tone.WARN, titleFa = "انسولین را زدی؟")
                BigButton("بگو زدم یا نزدم") { onNavigate(Destination.CONFIRM_PENDING) }
            }
            else -> NextStepCard(state.nextStep, onNavigate, onStartMeal)
        }

        state.alarmWarningFa?.let { InfoCard(it, Tone.WARN) }
        state.syncWarningFa?.let { InfoCard(it, Tone.PLAIN) }

        // Quiet summary: information only, no second decision.
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryRow("آخرین قند", state.lastGlucoseFa?.let { v -> state.lastGlucoseTimeFa?.let { "$v — ساعت $it" } ?: v } ?: "هنوز ثبت نشده")
                SummaryRow("آخرین انسولین سریع", state.lastRapidFa ?: "هنوز ثبت نشده")
                SummaryRow("انسولین پایه امروز", state.basalTodayFa ?: "هنوز ثبت نشده")
            }
        }

        SecondaryButton("ثبت قند") { onNavigate(Destination.GLUCOSE) }
        SecondaryButton("غذا و میان‌وعده") { onStartMeal(MealKind.SNACK) }
        SecondaryButton("نشانه افت دارد") { onNavigate(Destination.HYPO) }
    }
}

@Composable
private fun SummaryRow(labelFa: String, valueFa: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(labelFa, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valueFa, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NextStepCard(
    step: NextStepUi,
    onNavigate: (Destination) -> Unit,
    onStartMeal: (MealKind) -> Unit,
) {
    when (step) {
        is NextStepUi.DueNow -> {
            InfoCard(step.detailFa, Tone.ACCENT, titleFa = step.titleFa)
            BigButton(step.actionLabelFa) { onNavigate(step.target) }
        }
        is NextStepUi.MealStart -> {
            val title = if (step.meal == MealKind.SNACK) "وقت میان‌وعده است" else "وقت ${step.meal.labelFa} است"
            InfoCard(step.detailFa, Tone.ACCENT, titleFa = title)
            BigButton(if (step.meal == MealKind.SNACK) "شروع میان‌وعده" else "شروع غذا و انسولین") { onStartMeal(step.meal) }
        }
        is NextStepUi.Future -> InfoCard(
            "قدم بعدی: ${step.titleFa} — ساعت ${step.timeFa}${if (step.tomorrow) " فردا" else ""}. تا آن وقت کاری لازم نیست.",
            Tone.GOOD, titleFa = "قدم بعدی",
        )
        NextStepUi.AllDone -> InfoCard("همه‌چیز انجام شده. خیالت راحت.", Tone.GOOD, titleFa = "قدم بعدی")
        NextStepUi.Loading -> InfoCard("در حال خواندن دفتر…", Tone.PLAIN, titleFa = "قدم بعدی")
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun HomePreview() {
    DiabetesTheme {
        HomeScreen(
            state = HomeUiState(
                dateFa = "نمونه — یکشنبه",
                nextStep = NextStepUi.MealStart(MealKind.SNACK, "اول خوراکی را انتخاب کن؛ برنامه می‌گوید قند تازه لازم است یا نه."),
                lastGlucoseFa = "۱۱۶", lastGlucoseTimeFa = "۱۲:۳۰",
            ),
            onNavigate = {}, onStartMeal = {},
        )
    }
}
