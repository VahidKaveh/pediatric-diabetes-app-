package ir.ckar.diabetesapp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.domain.JALALI_MONTHS_FA
import ir.ckar.diabetesapp.domain.JalaliDate
import ir.ckar.diabetesapp.domain.faNum
import ir.ckar.diabetesapp.domain.isValidJalali
import ir.ckar.diabetesapp.domain.jalaliMonthDays

/**
 * Jalali (Solar Hijri) date picker and Persian-digit time picker.
 * Every date shown or chosen in the app is Jalali; no Gregorian
 * picker exists anywhere. Steppers keep it usable for the mother:
 * big targets, Persian digits, month names in Persian.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JalaliDatePickerDialog(
    initial: JalaliDate,
    onDismiss: () -> Unit,
    onConfirm: (JalaliDate) -> Unit,
) {
    var year by remember { mutableIntStateOf(initial.year) }
    var month by remember { mutableIntStateOf(initial.month) }
    var day by remember { mutableIntStateOf(initial.day) }
    val maxDay = jalaliMonthDays(year, month)
    if (day > maxDay) day = maxDay
    val picked = JalaliDate(year, month, day)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تاریخ را انتخاب کن", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "${faNum(day)} ${JALALI_MONTHS_FA[month - 1]} ${faNum(year)}",
                    style = MaterialTheme.typography.headlineMedium,
                )
                StepperRow("سال", faNum(year), { year-- }, { year++ })
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    JALALI_MONTHS_FA.forEachIndexed { index, name ->
                        FilterChip(
                            selected = month == index + 1,
                            onClick = { month = index + 1 },
                            label = { Text(name) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                StepperRow(
                    "روز", faNum(day),
                    { if (day > 1) day-- },
                    { if (day < maxDay) day++ },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (isValidJalali(picked)) onConfirm(picked) },
                enabled = isValidJalali(picked),
            ) { Text("درست است", style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

/** Hour/minute picker with Persian digits; returns "HH:MM" (Latin, internal). */
@Composable
fun TimeFaPickerDialog(
    titleFa: String,
    initialHhMm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val parts = initialHhMm.split(":")
    var hour by remember { mutableIntStateOf(parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 11) }
    var minute by remember { mutableIntStateOf(parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleFa, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "ساعت ${faNum(hour)}:${faNum(minute).padStart(2, '۰')}",
                    style = MaterialTheme.typography.headlineMedium,
                )
                StepperRow("ساعت", faNum(hour), { hour = (hour + 23) % 24 }, { hour = (hour + 1) % 24 })
                StepperRow(
                    "دقیقه", faNum(minute),
                    { minute = (minute + 59) % 60 },
                    { minute = (minute + 1) % 60 },
                )
                Text(
                    "دقیقه یکی‌یکی عوض می‌شود تا ساعت واقعی دقیق ثبت شود.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm("%02d:%02d".format(hour, minute))
            }) { Text("درست است", style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
private fun StepperRow(
    labelFa: String,
    valueFa: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(labelFa, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onMinus,
                modifier = Modifier.heightIn(min = 52.dp)
                    .semantics { contentDescription = "$labelFa کمتر" },
            ) { Text("−", style = MaterialTheme.typography.titleLarge) }
            Text(
                valueFa,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            OutlinedButton(
                onClick = onPlus,
                modifier = Modifier.heightIn(min = 52.dp)
                    .semantics { contentDescription = "$labelFa بیشتر" },
            ) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
    }
}
