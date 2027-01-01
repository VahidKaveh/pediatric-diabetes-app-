package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.LogEntryUi
import ir.ckar.diabetesapp.ui.ReportUiState
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/** Log book: read first; editing is a deliberate, reasoned action. */
@Composable
fun LogScreen(
    entries: List<LogEntryUi>,
    showDeleted: Boolean,
    onToggleDeleted: (Boolean) -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit = {},
    onLoadMore: () -> Unit,
    hasMore: Boolean,
) {
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    Page {
        ScreenTitle("دفتر ثبت")
        if (entries.isEmpty()) {
            InfoCard("دفتر هنوز خالی است؛ چیزی گم نشده.", Tone.ACCENT)
        }
        entries.forEach { entry ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(entry.titleFa, style = MaterialTheme.typography.titleMedium)
                    Text(entry.timeFa, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(entry.detailFa, style = MaterialTheme.typography.bodyLarge)
                    entry.statusFa?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (entry.editable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onEdit(entry.id) }, modifier = Modifier.heightIn(min = 52.dp)) {
                                Text("اصلاح این ثبت")
                            }
                            OutlinedButton(onClick = { confirmDeleteId = entry.id }, modifier = Modifier.heightIn(min = 52.dp)) {
                                Text("حذف این ثبت اشتباه")
                            }
                        }
                        if (confirmDeleteId == entry.id) {
                            Text("این ثبت اشتباه حذف شود؟")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    confirmDeleteId = null
                                    onDelete(entry.id)
                                }, modifier = Modifier.heightIn(min = 52.dp)) {
                                    Text("بله، حذف کن")
                                }
                                OutlinedButton(onClick = { confirmDeleteId = null }, modifier = Modifier.heightIn(min = 52.dp)) {
                                    Text("نه")
                                }
                            }
                        }
                    }
                }
            }
        }
        if (hasMore) SecondaryButton("قدیمی‌ترها را نشان بده") { onLoadMore() }
        SecondaryButton(if (showDeleted) "حذف‌شده‌ها را پنهان کن" else "نمایش حذف‌شده‌ها") { onToggleDeleted(!showDeleted) }
    }
}

/**
 * Safe edit: previous value stays in history; a reason is mandatory.
 * The caller validates and performs the correction.
 */
@Composable
fun LogEditScreen(
    entryTitleFa: String,
    currentValueFa: String,
    errorFa: String?,
    explanationFa: String = "",
    saving: Boolean,
    onSave: (String, String, String) -> Unit,
    onBack: () -> Unit,
) {
    var value by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var explanation by remember(explanationFa) { mutableStateOf(explanationFa) }
    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    "ذخیره اصلاح",
                    enabled = value.isNotBlank() && reason.isNotBlank() && !saving,
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f),
                ) { onSave(value, reason, explanation) }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("اصلاح ثبت", entryTitleFa)
        InfoCard("مقدار قبلی در تاریخچه می‌ماند و پاک نمی‌شود. مقدار فعلی: $currentValueFa", Tone.ACCENT)
        ir.ckar.diabetesapp.ui.components.BigNumberField(value, { value = it }, "مقدار درست", decimal = true, errorFa = errorFa)
        androidx.compose.material3.OutlinedTextField(
            value = reason, onValueChange = { reason = it },
            label = { Text("دلیل اصلاح (لازم است)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        )
        androidx.compose.material3.OutlinedTextField(
            value = explanation, onValueChange = { explanation = it },
            label = { Text("توضیح (اختیاری)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        )
    }
}

/** Doctor report: summary first, then one export decision at a time. */
@Composable
fun ReportScreen(
    state: ReportUiState,
    onRange: (String) -> Unit,
    onSharePdf: () -> Unit,
    onShareCsv: () -> Unit,
    onSaveToFile: () -> Unit,
    onBack: () -> Unit = {},
) {
    Page(
        bottomBar = {
            if (state.emptyFa == null) {
                BigButton(
                    "اشتراک‌گذاری PDF", enabled = !state.exporting,
                    iconRes = R.drawable.ic_share,
                ) { onSharePdf() }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryButton(
                        "اشتراک‌گذاری CSV", enabled = !state.exporting,
                        modifier = Modifier.weight(1f),
                    ) { onShareCsv() }
                    SecondaryButton(
                        "ذخیره CSV در فایل گوشی", enabled = !state.exporting,
                        iconRes = R.drawable.ic_backup,
                        modifier = Modifier.weight(1f),
                    ) { onSaveToFile() }
                }
            }
        },
    ) {
        ScreenTitle("گزارش پزشک", state.rangeLabelFa.ifBlank { null })
        SecondaryButton("برگرد") { onBack() }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(7 to "۷ روز", 14 to "۱۴ روز", 30 to "۳۰ روز")
                .forEach { (days, range) ->
                    OutlinedButton(
                        onClick = { onRange(range) },
                        modifier = Modifier.heightIn(min = 56.dp)
                            .semantics {
                                selected = state.rangeDays == days
                            },
                    ) {
                        Text(
                            if (state.rangeDays == days)
                                "✓ $range" else range)
                    }
                }
        }
        if (state.emptyFa != null) {
            InfoCard(state.emptyFa, Tone.ACCENT)
        } else {
            // test34: three compact sections, not dozens of cards.
            if (state.doctorLinesFa.isNotEmpty()) {
                InfoCard(
                    state.doctorLinesFa.joinToString("\n"),
                    Tone.ACCENT, titleFa = "جدول پزشک",
                    alwaysExpanded = true,
                )
            }
            if (state.foodLinesFa.isNotEmpty()) {
                InfoCard(
                    state.foodLinesFa.joinToString("\n"),
                    Tone.ACCENT, titleFa = "گزارش غذا",
                    alwaysExpanded = true,
                )
            }
            if (state.statsLinesFa.isNotEmpty()) {
                InfoCard(
                    state.statsLinesFa.joinToString("\n"),
                    Tone.ACCENT, titleFa = "خلاصه",
                    alwaysExpanded = true,
                )
            }
            if (state.doctorLinesFa.isEmpty() &&
                state.foodLinesFa.isEmpty() &&
                state.statsLinesFa.isEmpty()) {
                state.summaryLinesFa.forEach { line ->
                    InfoCard(line, Tone.ACCENT)
                }
            }
        }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun LogPreview() {
    DiabetesTheme {
        LogScreen(
            entries = listOf(LogEntryUi("1", "غذا و انسولین", "نمونه: میان‌وعده، ۱ واحد تزریق شد", "۱۶:۳۰", editable = true)),
            showDeleted = false, onToggleDeleted = {}, onEdit = {}, onLoadMore = {}, hasMore = false,
        )
    }
}
