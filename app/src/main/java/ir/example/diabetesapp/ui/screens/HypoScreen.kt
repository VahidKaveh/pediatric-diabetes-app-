package ir.example.diabetesapp.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import ir.example.diabetesapp.ui.HypoUiState
import ir.example.diabetesapp.ui.components.BigButton
import ir.example.diabetesapp.ui.components.BigNumberField
import ir.example.diabetesapp.ui.components.InfoCard
import ir.example.diabetesapp.ui.components.Page
import ir.example.diabetesapp.ui.components.ScreenTitle
import ir.example.diabetesapp.ui.components.SecondaryButton
import ir.example.diabetesapp.ui.components.Tone
import ir.example.diabetesapp.ui.theme.DiabetesTheme

/**
 * Hypo flow: one step at a time. Treatment amount and retest timing
 * come from the doctor order via the domain layer — never hard-coded
 * here. Closing without saving needs an explicit second decision.
 */
@Composable
fun HypoScreen(
    state: HypoUiState,
    onSubmitGlucose: (String) -> Unit,
    onTreatmentGiven: () -> Unit,
    onCloseWithoutSaving: () -> Unit,
    onDoneHome: () -> Unit,
) {
    var glucose by remember { mutableStateOf("") }
    var confirmClose by remember { mutableStateOf(false) }

    Page {
        ScreenTitle("افت قند")
        if (state.instructionFa.isNotBlank()) {
            InfoCard(state.instructionFa, if (state.step == HypoUiState.Step.RECOVERED) Tone.GOOD else Tone.DANGER)
        }
        when (state.step) {
            HypoUiState.Step.ENTER_GLUCOSE, HypoUiState.Step.RETEST -> {
                BigNumberField(
                    glucose, { glucose = it },
                    labelFa = if (state.step == HypoUiState.Step.RETEST) "حالا دوباره تست بگیر. قند چنده؟" else "قند الان چنده؟",
                    errorFa = state.errorFa,
                )
                BigButton("ثبت کن", enabled = glucose.isNotBlank() && !state.saving) { onSubmitGlucose(glucose) }
            }
            HypoUiState.Step.TREAT_AND_WAIT -> {
                state.treatmentFa?.let { InfoCard(it, Tone.WARN, titleFa = "همین حالا بده") }
                state.retestInMinutesFa?.let {
                    InfoCard("برنامه $it دیگر برای تست دوباره یادآوری می‌کند. تا آن وقت کنارش بمان.", Tone.PLAIN)
                }
                BigButton("دادم") { onTreatmentGiven() }
            }
            HypoUiState.Step.RECOVERED -> {
                BigButton("برگرد به خانه") { onDoneHome() }
            }
        }
        if (state.step != HypoUiState.Step.RECOVERED) {
            if (!confirmClose) {
                SecondaryButton("بستن این افت بدون ثبت") { confirmClose = true }
            } else {
                InfoCard("این افت بدون ثبت بسته شود؟ تست‌هایش پاک می‌شود.", Tone.WARN)
                BigButton("بله، بدون ثبت ببند", danger = true) { onCloseWithoutSaving() }
                SecondaryButton("نه، ادامه می‌دهم") { confirmClose = false }
            }
        }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun HypoPreview() {
    DiabetesTheme {
        HypoScreen(
            state = HypoUiState(instructionFa = "نمونه: نشانه افت دارد؛ اول قند را بگیر."),
            onSubmitGlucose = {}, onTreatmentGiven = {}, onCloseWithoutSaving = {}, onDoneHome = {},
        )
    }
}
