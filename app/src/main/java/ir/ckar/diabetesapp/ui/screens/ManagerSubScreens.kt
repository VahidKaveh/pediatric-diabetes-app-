package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.AlarmTimesUiState
import ir.ckar.diabetesapp.ui.EmergencyEditUiState
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.BigNumberField
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.TimeFaPickerDialog
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.faDigits
import ir.ckar.diabetesapp.ui.normalizeDigits

/** Manager editor for emergency contact card (phones, hospital, notes). */
@Composable
fun EmergencyEditScreen(
    state: EmergencyEditUiState,
    saving: Boolean,
    onSave: (
        doctorName: String,
        doctorPhone: String,
        parentPhone: String,
        hospital: String,
        notes: String,
    ) -> Unit,
    onBack: () -> Unit,
) {
    var doctorName by remember(state.doctorName) { mutableStateOf(state.doctorName) }
    var doctorPhone by remember(state.doctorPhone) { mutableStateOf(state.doctorPhone) }
    var parentPhone by remember(state.parentPhone) { mutableStateOf(state.parentPhone) }
    var hospital by remember(state.hospital) { mutableStateOf(state.hospital) }
    var notes by remember(state.notes) { mutableStateOf(state.notes) }

    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    if (saving) "در حال ذخیره…" else "ذخیره کارت اضطراری",
                    enabled = !saving,
                    loading = saving,
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f),
                ) { onSave(doctorName, doctorPhone, parentPhone, hospital, notes) }
                SecondaryButton(
                    "برگرد",
                    iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("کارت اضطراری", "شماره‌ها و اطلاعات تماس را اینجا بنویس.")
        state.errorFa?.let { InfoCard(it, Tone.DANGER, alwaysExpanded = true) }
        state.savedFa?.let { InfoCard(it, Tone.GOOD, alwaysExpanded = true) }
        OutlinedTextField(
            value = doctorName,
            onValueChange = { doctorName = it },
            label = { Text("نام پزشک") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        BigNumberField(
            value = doctorPhone,
            onValueChange = { doctorPhone = it },
            labelFa = "شماره تماس پزشک",
        )
        BigNumberField(
            value = parentPhone,
            onValueChange = { parentPhone = it },
            labelFa = "شماره تماس والدین / خانواده",
        )
        OutlinedTextField(
            value = hospital,
            onValueChange = { hospital = it },
            label = { Text("نام بیمارستان یا مرکز درمان") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("یادداشت کوتاه اضطراری (اختیاری)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        )
    }
}

/** Alarm, fasting, sleep and night-check times (test41: open without
 * the manager PIN; critical reminders stay locked on, see below). */
@Composable
fun AlarmTimesScreen(
    state: AlarmTimesUiState,
    saving: Boolean,
    onSave: (AlarmTimesUiState) -> Unit,
    onBack: () -> Unit,
) {
    var form by remember(
        state.fastingTime, state.beforeLunchTime, state.beforeSnackTime,
        state.beforeDinnerTime, state.bedtimeTime, state.nightTime,
        state.fastingEnabled, state.beforeLunchEnabled, state.beforeSnackEnabled,
        state.beforeDinnerEnabled, state.bedtimeEnabled, state.nightEnabled,
        state.basalEnabled, state.twoHourAfterMealEnabled, state.hypoRetestEnabled,
        state.lateFatProteinEnabled, state.sickRecheckEnabled,
        state.ketoneRecheckEnabled, state.highRecheckEnabled,
        state.staleGlucoseEnabled, state.confirmInsulinEnabled,
        state.familyMessageNotifEnabled, state.appUpdateNotifEnabled,
        state.titrationNotifEnabled, state.adviceNotifEnabled,
        state.sound, state.vibrate, state.repeatMinutesFa,
        state.routineLearningEnabled, state.pinnedRoutineEvents,
    ) { mutableStateOf(state) }

    var activePicker by remember { mutableStateOf<String?>(null) }

    when (activePicker) {
        "fasting" -> TimeFaPickerDialog(
            "ساعت قند ناشتا", normalizeDigits(form.fastingTime),
            onDismiss = { activePicker = null },
            onConfirm = { form = form.copy(fastingTime = it); activePicker = null },
        )
        "lunch" -> TimeFaPickerDialog(
            "ساعت قبل ناهار", normalizeDigits(form.beforeLunchTime),
            onDismiss = { activePicker = null },
            onConfirm = { form = form.copy(beforeLunchTime = it); activePicker = null },
        )
        "snack" -> TimeFaPickerDialog(
            "ساعت قبل میان‌وعده", normalizeDigits(form.beforeSnackTime),
            onDismiss = { activePicker = null },
            onConfirm = { form = form.copy(beforeSnackTime = it); activePicker = null },
        )
        "dinner" -> TimeFaPickerDialog(
            "ساعت قبل شام", normalizeDigits(form.beforeDinnerTime),
            onDismiss = { activePicker = null },
            onConfirm = { form = form.copy(beforeDinnerTime = it); activePicker = null },
        )
        "bedtime" -> TimeFaPickerDialog(
            "ساعت قبل خواب", normalizeDigits(form.bedtimeTime),
            onDismiss = { activePicker = null },
            onConfirm = { form = form.copy(bedtimeTime = it); activePicker = null },
        )
        "night" -> TimeFaPickerDialog(
            "ساعت چک شب", normalizeDigits(form.nightTime),
            onDismiss = { activePicker = null },
            onConfirm = { form = form.copy(nightTime = it); activePicker = null },
        )
    }

    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    if (saving) "در حال ذخیره…" else "ذخیره زمان‌ها",
                    enabled = !saving,
                    loading = saving,
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f),
                ) { onSave(form) }
                SecondaryButton(
                    "برگرد",
                    iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("آلارم‌ها و اعلان‌ها", "هر یادآوری را جدا روشن یا خاموش کن؛ ساعت‌ها هم همین‌جا هستند.")
        state.errorFa?.let { InfoCard(it, Tone.DANGER, alwaysExpanded = true) }
        state.savedFa?.let { InfoCard(it, Tone.GOOD, alwaysExpanded = true) }
        if (!state.managerUnlocked) {
            InfoCard(
                "فقط چک شب، انسولین پایه، تست دوباره افت و چک کتون برای ایمنی با رمز مدیر خاموش می‌شوند و ساعت چک شب هم بدون رمز مدیر عوض نمی‌شود؛ بقیه را همین‌جا می‌شود روشن و خاموش کرد.",
                Tone.ACCENT, alwaysExpanded = true,
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth().testTag("routine_learning_card"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "یادگیری هوشمند ساعت‌های روتین",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "ساعت یادآوری‌ها کم‌کم به عادت خانواده نزدیک می‌شود. انسولین پایه و چک شب قفل همیشگی‌اند و هیچ‌وقت جابه‌جا نمی‌شوند.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.routineDayTypeFa.isNotBlank()) {
                    Text(
                        "امروز: ${state.routineDayTypeFa} • پیگیری ملایم: ۲۰ دقیقه بعد",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ToggleRow(
                    labelFa = "یادگیری هوشمند فعال باشد",
                    checked = form.routineLearningEnabled,
                    testTag = "routine_learning_toggle",
                ) { form = form.copy(routineLearningEnabled = it) }
            }
        }

        if (state.routineSlots.isNotEmpty()) {
            state.routineSlots.forEach { slot ->
                /* test26/K01: basal + night check are always locked;
                   the toggle is shown locked and cannot be opened. */
                val alwaysLocked = slot.eventWire in
                    ir.ckar.diabetesapp.domain.ALWAYS_LOCKED_ROUTINE_EVENTS
                val isPinned = alwaysLocked ||
                    slot.eventWire in form.pinnedRoutineEvents
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("routine_slot_${slot.eventWire}"),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ToggleRow(
                            labelFa = if (alwaysLocked) {
                                "${slot.labelFa} — قفل همیشگی (دستور پزشک)"
                            } else {
                                "${slot.labelFa} — قفل دستی"
                            },
                            checked = isPinned,
                            testTag = "routine_pin_${slot.eventWire}",
                            enabled = !alwaysLocked,
                        ) { pin ->
                            val nextPins = if (pin) {
                                form.pinnedRoutineEvents + slot.eventWire
                            } else {
                                form.pinnedRoutineEvents - slot.eventWire
                            }
                            form = form.copy(pinnedRoutineEvents = nextPins)
                        }
                        Text(
                            "ساعت مدیر: ${faDigits(slot.managerTime)}  •  اعمال‌شده: ${faDigits(slot.appliedTime)}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            "منبع: ${slot.sourceFa}  •  وضعیت: ${slot.stabilityFa}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            slot.weekdaySummaryFa,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            slot.weekendSummaryFa,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        slot.constraintNoteFa?.let { note ->
                            Text(
                                note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (slot.excludedSickDays > 0) {
                            Text(
                                "روزهای بیماری کنار گذاشته‌شده: ${faDigits(slot.excludedSickDays.toString())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        TimeSlotRow("قند ناشتا", form.fastingTime, form.fastingEnabled,
            onToggle = { form = form.copy(fastingEnabled = it) },
            onPick = { activePicker = "fasting" })
        TimeSlotRow("قبل ناهار", form.beforeLunchTime, form.beforeLunchEnabled,
            onToggle = { form = form.copy(beforeLunchEnabled = it) },
            onPick = { activePicker = "lunch" })
        TimeSlotRow("قبل میان‌وعده", form.beforeSnackTime, form.beforeSnackEnabled,
            onToggle = { form = form.copy(beforeSnackEnabled = it) },
            onPick = { activePicker = "snack" })
        TimeSlotRow("قبل شام", form.beforeDinnerTime, form.beforeDinnerEnabled,
            onToggle = { form = form.copy(beforeDinnerEnabled = it) },
            onPick = { activePicker = "dinner" })
        TimeSlotRow("قبل خواب", form.bedtimeTime, form.bedtimeEnabled,
            onToggle = { form = form.copy(bedtimeEnabled = it) },
            onPick = { activePicker = "bedtime" })
        TimeSlotRow(
            if (!state.managerUnlocked && state.nightEnabled) {
                "چک شب — برای ایمنی روشن می‌ماند"
            } else "چک شب",
            form.nightTime, form.nightEnabled,
            onToggle = { form = form.copy(nightEnabled = it) },
            onPick = { activePicker = "night" },
            toggleEnabled = state.managerUnlocked || !state.nightEnabled,
            /* U54-03: the night-check TIME is doctor-locked too —
               without the manager PIN the picker never opens. */
            pickEnabled = state.managerUnlocked,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("یادآوری‌های مهم (خاموش‌کردن با رمز مدیر)",
                    style = MaterialTheme.typography.titleMedium)
                ToggleRow(
                    "یادآوری انسولین پایه", form.basalEnabled,
                    enabled = state.managerUnlocked || !state.basalEnabled,
                ) {
                    form = form.copy(basalEnabled = it)
                }
                ToggleRow(
                    "یادآوری تست دوباره افت", form.hypoRetestEnabled,
                    enabled = state.managerUnlocked || !state.hypoRetestEnabled,
                ) {
                    form = form.copy(hypoRetestEnabled = it)
                }
                ToggleRow(
                    "یادآوری چک دوباره کتون", form.ketoneRecheckEnabled,
                    enabled = state.managerUnlocked ||
                        !state.ketoneRecheckEnabled,
                ) {
                    form = form.copy(ketoneRecheckEnabled = it)
                }
                Text("یادآوری‌های چک قند",
                    style = MaterialTheme.typography.titleMedium)
                ToggleRow(
                    "یادآوری دو ساعت بعد غذا", form.twoHourAfterMealEnabled,
                ) {
                    form = form.copy(twoHourAfterMealEnabled = it)
                }
                ToggleRow(
                    "چک دیررس بعد غذای چرب", form.lateFatProteinEnabled,
                ) {
                    form = form.copy(lateFatProteinEnabled = it)
                }
                ToggleRow(
                    "چک دوباره روز بیماری", form.sickRecheckEnabled,
                ) {
                    form = form.copy(sickRecheckEnabled = it)
                }
                ToggleRow(
                    "چک دوباره بعد قند بالا", form.highRecheckEnabled,
                ) {
                    form = form.copy(highRecheckEnabled = it)
                }
                ToggleRow(
                    "یادآوری اگر مدت زیادی قند گرفته نشد",
                    form.staleGlucoseEnabled,
                ) {
                    form = form.copy(staleGlucoseEnabled = it)
                }
                ToggleRow(
                    "یادآوری تأیید انسولین", form.confirmInsulinEnabled,
                ) {
                    form = form.copy(confirmInsulinEnabled = it)
                }
                Text("اعلان‌های دیگر",
                    style = MaterialTheme.typography.titleMedium)
                ToggleRow(
                    "اعلان پیام خانواده", form.familyMessageNotifEnabled,
                ) {
                    form = form.copy(familyMessageNotifEnabled = it)
                }
                ToggleRow(
                    "اعلان نسخه تازه برنامه", form.appUpdateNotifEnabled,
                ) {
                    form = form.copy(appUpdateNotifEnabled = it)
                }
                ToggleRow(
                    "اعلان تغییر مقدار انسولین", form.titrationNotifEnabled,
                ) {
                    form = form.copy(titrationNotifEnabled = it)
                }
                ToggleRow(
                    "اعلان قدم بعدی بعد ثبت قند از اعلان",
                    form.adviceNotifEnabled,
                ) {
                    form = form.copy(adviceNotifEnabled = it)
                }
                Text("صدا و لرزش",
                    style = MaterialTheme.typography.titleMedium)
                ToggleRow("صدای آلارم", form.sound) {
                    form = form.copy(sound = it)
                }
                ToggleRow("لرزش آلارم", form.vibrate) {
                    form = form.copy(vibrate = it)
                }
                ToggleRow(
                    "صدای آلارم حتی در سایلنت و مزاحم نشوید",
                    form.bypassSilentDnd,
                ) {
                    form = form.copy(bypassSilentDnd = it)
                }
                Text(
                    "پیشنهاد ما روشن است؛ آلارم قند حیاتی است. " +
                    "برای مزاحم نشوید، اجازه‌اش را هم در «آلارم‌ها و اجازه‌ها» بده.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        BigNumberField(
            value = form.repeatMinutesFa,
            onValueChange = { form = form.copy(repeatMinutesFa = it) },
            labelFa = "تکرار آلارم عقب‌افتاده (دقیقه)",
            helperFa = "بین ۱ تا ۱۲۰ دقیقه.",
        )
    }
}

@Composable
private fun TimeSlotRow(
    titleFa: String,
    timeHhMm: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onPick: () -> Unit,
    toggleEnabled: Boolean = true,
    pickEnabled: Boolean = true,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToggleRow(titleFa, enabled, enabled = toggleEnabled,
                onCheckedChange = onToggle)
            SecondaryButton(
                "ساعت $titleFa: ${faDigits(normalizeDigits(timeHhMm))}",
                iconRes = R.drawable.ic_clock,
                enabled = enabled && pickEnabled,
            ) { onPick() }
        }
    }
}

@Composable
private fun ToggleRow(
    labelFa: String,
    checked: Boolean,
    testTag: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            labelFa,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        val switchMod = Modifier.semantics { contentDescription = labelFa }.let {
            if (testTag != null) it.testTag(testTag) else it
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = switchMod,
        )
    }
}
