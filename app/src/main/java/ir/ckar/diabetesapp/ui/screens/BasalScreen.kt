package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.EntryTimeSelector
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.faDigits

/** Basal insulin confirmation: amount/time default to doctor settings; optional «ساعت دیگر». */
@Composable
fun BasalScreen(
    detailFa: String,
    saving: Boolean,
    onRecord: (done: Boolean) -> Unit,
    onBack: () -> Unit,
    basalSet: Boolean = true,
    scheduledTime: String = "11:00",
    onRecordWithTime: ((Boolean, String?, String) -> Unit)? = null,
) {
    var manualTime by rememberSaveable(scheduledTime) { mutableStateOf<String?>(null) }
    var explanation by rememberSaveable { mutableStateOf("") }
    Page(
        bottomBar = {
            if (basalSet) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BigButton(
                        "زدم، ثبت کن", enabled = !saving,
                        iconRes = R.drawable.ic_check_circle,
                        modifier = Modifier.weight(1.4f),
                    ) {
                        if (onRecordWithTime != null) onRecordWithTime(true, manualTime, explanation)
                        else onRecord(true)
                    }
                    SecondaryButton(
                        "نزدم / جا افتاد", enabled = !saving,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (onRecordWithTime != null) onRecordWithTime(false, manualTime, explanation)
                        else onRecord(false)
                    }
                }
            }
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("انسولین پایه")
        if (detailFa.isNotBlank()) {
            InfoCard(detailFa, Tone.ACCENT, titleFa = "دستور پزشک", alwaysExpanded = true)
        }
        if (basalSet) {
            androidx.compose.material3.OutlinedTextField(
                value = explanation, onValueChange = { explanation = it },
                label = { androidx.compose.material3.Text("توضیح (اختیاری)") },
                modifier = Modifier.fillMaxWidth(),
            )
            EntryTimeSelector(
                defaultLabelFa = "ساعت برنامه (${faDigits(scheduledTime)})",
                manualTimeHhMm = manualTime,
                initialPickerHhMm = scheduledTime,
                pickerTitleFa = "ساعت واقعی تزریق پایه",
                onTimeChanged = { manualTime = it },
            )
        }
    }
}
