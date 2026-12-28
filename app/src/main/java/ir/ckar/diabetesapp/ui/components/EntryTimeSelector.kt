package ir.ckar.diabetesapp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.domain.resolveManualTimeMs
import ir.ckar.diabetesapp.domain.tehranDayKey
import ir.ckar.diabetesapp.ui.faDigits
import ir.ckar.diabetesapp.ui.normalizeDigits

/**
 * Compact 2-chip time selector shared across glucose, meal/snack,
 * rapid insulin, and basal screens. Keeps the default clean («الان»
 * or the doctor-ordered basal time) and offers «ساعت دیگر» via the
 * existing Persian TimeFaPickerDialog.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EntryTimeSelector(
    defaultLabelFa: String,
    manualTimeHhMm: String?,
    initialPickerHhMm: String,
    pickerTitleFa: String = "ساعت واقعی",
    onTimeChanged: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }

    if (showPicker) {
        TimeFaPickerDialog(
            titleFa = pickerTitleFa,
            initialHhMm = normalizeDigits(manualTimeHhMm ?: initialPickerHhMm),
            onDismiss = { showPicker = false },
            onConfirm = { picked ->
                showPicker = false
                onTimeChanged(picked)
            },
        )
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = manualTimeHhMm == null,
            onClick = { onTimeChanged(null) },
            label = { Text(defaultLabelFa, style = MaterialTheme.typography.labelLarge) },
            modifier = Modifier.heightIn(min = 48.dp).testTag("time_chip_default"),
        )
        FilterChip(
            selected = manualTimeHhMm != null,
            onClick = { showPicker = true },
            label = {
                Text(
                    if (manualTimeHhMm == null) {
                        "ساعت دیگر"
                    } else {
                        /* test26: a future-looking pick rolls to
                           yesterday; say so on the chip itself so
                           nobody records against the wrong day. */
                        val nowMs = System.currentTimeMillis()
                        val resolved = resolveManualTimeMs(
                            normalizeDigits(manualTimeHhMm), nowMs,
                        )
                        val dayFa = if (resolved != null &&
                            tehranDayKey(resolved) != tehranDayKey(nowMs)
                        ) "دیروز" else "امروز"
                        "$dayFa ساعت " +
                            faDigits(normalizeDigits(manualTimeHhMm))
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            },
            modifier = Modifier.heightIn(min = 48.dp).testTag("time_chip_manual"),
        )
    }
}
