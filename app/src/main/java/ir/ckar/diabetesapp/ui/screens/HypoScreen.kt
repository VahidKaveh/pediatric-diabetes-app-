package ir.ckar.diabetesapp.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.HypoUiState
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.BigNumberField
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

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
    onOpenLesson: (String) -> Unit = {},
) {
    var glucose by remember(state.step) { mutableStateOf("") }
    var confirmClose by remember { mutableStateOf(false) }

    Page(
        bottomBar = {
            when (state.step) {
                HypoUiState.Step.ENTER_GLUCOSE, HypoUiState.Step.RETEST ->
                    BigButton(
                        "ثبت کن",
                        enabled = glucose.isNotBlank() && !state.saving,
                        iconRes = R.drawable.ic_droplet,
                    ) { onSubmitGlucose(glucose) }
                HypoUiState.Step.TREAT_AND_WAIT ->
                    BigButton("دادم", iconRes = R.drawable.ic_check_circle) {
                        onTreatmentGiven()
                    }
                HypoUiState.Step.RECOVERED ->
                    BigButton("برگرد به خانه", iconRes = R.drawable.ic_home) {
                        onDoneHome()
                    }
            }
        },
    ) {
        ScreenTitle("افت قند")
        if (state.instructionFa.isNotBlank()) {
            InfoCard(state.instructionFa, if (state.step == HypoUiState.Step.RECOVERED) Tone.GOOD else Tone.DANGER, alwaysExpanded = true)
        }
        when (state.step) {
            HypoUiState.Step.ENTER_GLUCOSE, HypoUiState.Step.RETEST -> {
                BigNumberField(
                    glucose, { glucose = it },
                    labelFa = if (state.step == HypoUiState.Step.RETEST) "حالا دوباره تست بگیر. قند چنده؟" else "قند الان چنده؟",
                    errorFa = state.errorFa,
                )
            }
            HypoUiState.Step.TREAT_AND_WAIT -> {
                state.treatmentFa?.let { InfoCard(it, Tone.DANGER, titleFa = "همین حالا بده", alwaysExpanded = true) }
                state.retestInMinutesFa?.let {
                    /* test48: no unconditional delivery promise. */
                    InfoCard("حدود $it دیگر دوباره تست بگیر. یادآوری برنامه هم تنظیم شده، ولی فقط به آن تکیه نکن؛ کنارش بمان و ساعت را خودت هم نگاه کن.", Tone.WARN, alwaysExpanded = true)
                }
            }
            HypoUiState.Step.RECOVERED -> Unit
        }
        SecondaryButton("آموزش سریع افت قند", iconRes = R.drawable.ic_book) {
            onOpenLesson("hypo")
        }
        if (state.step != HypoUiState.Step.RECOVERED) {
            if (!confirmClose) {
                SecondaryButton("بستن این افت بدون ثبت") { confirmClose = true }
            } else {
                InfoCard("این افت بدون ثبت بسته شود؟ تست‌هایش پاک می‌شود.", Tone.WARN, alwaysExpanded = true)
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
