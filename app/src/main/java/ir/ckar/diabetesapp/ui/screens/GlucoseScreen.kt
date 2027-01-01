package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.GlucoseUiState
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.BigNumberField
import ir.ckar.diabetesapp.ui.components.EntryTimeSelector
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.components.TodayAccordion
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/**
 * Glucose entry: one number, one save button. Symptoms/ketone appear
 * only when the domain asks for them (illness / high reading), never
 * as permanent clutter. onSave receives raw ASCII digits; validation
 * and any follow-up decision belong to the domain layer.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun GlucoseScreen(
    state: GlucoseUiState,
    onSave: (String, List<String>, String?, String) -> Unit,
    onBack: () -> Unit,
    onOpenLesson: (String) -> Unit = {},
    onManualTimeChanged: (String?) -> Unit = {},
) {
    var glucose by remember { mutableStateOf("") }
    var ketone by remember { mutableStateOf<String?>(null) }
    var noStrip by remember { mutableStateOf(false) }
    var selectedSymptoms by remember { mutableStateOf<Set<String>>(emptySet()) }
    var explanation by remember { mutableStateOf("") }

    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    "درست است، ثبت کن",
                    enabled = glucose.isNotBlank() && !state.saving,
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f),
                ) {
                    /* test48: hidden selections never submit. */
                    onSave(
                        glucose,
                        if (state.showSymptoms) {
                            selectedSymptoms
                                .filter { it in state.symptomOptionsFa }
                        } else emptyList(),
                        if (state.showKetone) ketone else null,
                        explanation,
                    )
                }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle(state.labelFa, state.contextLabelFa)
        TodayAccordion("قندهای امروز", state.todayGlucoseFa)
        BigNumberField(
            value = glucose, onValueChange = { glucose = it },
            labelFa = "عدد قند",
            helperFa = "عدد دستگاه قند را همان‌طور که هست بنویس.",
            errorFa = state.errorFa,
            // Widget/alarm entry lands here: keyboard ready,
            // one tap from the home screen to typing the value.
            autoFocus = true,
        )
        androidx.compose.material3.OutlinedTextField(
            value = explanation, onValueChange = { explanation = it },
            label = { Text("توضیح (اختیاری)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        EntryTimeSelector(
            defaultLabelFa = "الان",
            manualTimeHhMm = state.manualTimeHhMm,
            initialPickerHhMm = state.nowTimeHhMm,
            pickerTitleFa = "ساعت واقعی قند",
            onTimeChanged = onManualTimeChanged,
        )

        if (state.showSymptoms && state.symptomOptionsFa.isNotEmpty()) {
            Text("حالش خوب نیست؟ روی هر کدام که هست بزن (اختیاری)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.symptomOptionsFa.forEach { symptom ->
                    FilterChip(
                        selected = symptom in selectedSymptoms,
                        onClick = {
                            selectedSymptoms = if (symptom in selectedSymptoms) selectedSymptoms - symptom else selectedSymptoms + symptom
                        },
                        label = { Text(symptom) },
                        modifier = Modifier.heightIn(min = 52.dp),
                    )
                }
            }
        }

        if (state.showKetone) {
            InfoCard(
                "اگر کتون را چک کردی، نتیجه روی نوار را انتخاب کن. " +
                    ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_DETAIL_FA,
                Tone.WARN, titleFa = "کتون — نوار داری؟",
                summaryFa = "اگر کتون را چک کردی، نتیجه روی نوار را بزن.",
                alwaysExpanded = true,
            )
            SecondaryButton("نوار ندارم") { noStrip = true }
            SecondaryButton("آموزش قند بالا و کتون", iconRes = R.drawable.ic_book) {
                onOpenLesson("ketone-sick")
            }
            if (noStrip) {
                InfoCard(
                    ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_DETAIL_FA,
                    Tone.DANGER, titleFa = "نوار نداری؛ این کار را بکن",
                    summaryFa = ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_SHORT_FA,
                    alwaysExpanded = true,
                )
            }
            Text("نتیجه کتون (اختیاری)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    "negative" to "منفی", "trace" to "ناچیز", "small" to "کم (+)",
                    "moderate" to "متوسط (++)", "large" to "زیاد (+++)",
                ).forEach { (wire, label) ->
                    FilterChip(
                        selected = ketone == wire,
                        onClick = { ketone = if (ketone == wire) null else wire },
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 52.dp),
                    )
                }
            }
        }

    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun GlucosePreview() {
    DiabetesTheme {
        GlucoseScreen(
            state = GlucoseUiState(contextLabelFa = "قبل خواب — قند را اندازه‌گیری کن."),
            onSave = { _, _, _, _ -> }, onBack = {},
        )
    }
}
