package ir.example.diabetesapp.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.example.diabetesapp.ui.AnalysisUiState
import ir.example.diabetesapp.ui.Destination
import ir.example.diabetesapp.ui.DoctorOrderUiState
import ir.example.diabetesapp.ui.EmergencyUiState
import ir.example.diabetesapp.ui.ManagerUiState
import ir.example.diabetesapp.ui.PairingUiState
import ir.example.diabetesapp.ui.PermissionsUiState
import ir.example.diabetesapp.ui.components.BigButton
import ir.example.diabetesapp.ui.components.BigNumberField
import ir.example.diabetesapp.ui.components.InfoCard
import ir.example.diabetesapp.ui.components.Page
import ir.example.diabetesapp.ui.components.ScreenTitle
import ir.example.diabetesapp.ui.components.SecondaryButton
import ir.example.diabetesapp.ui.components.Tone
import ir.example.diabetesapp.ui.theme.DiabetesTheme

/** «بیشتر»: everything that is not a daily decision, one tap each. */
@Composable
fun MoreScreen(onNavigate: (Destination) -> Unit) {
    Page {
        ScreenTitle("بیشتر")
        BigButton("گزارش پزشک") { onNavigate(Destination.REPORT) }
        SecondaryButton("تحلیل") { onNavigate(Destination.ANALYSIS) }
        SecondaryButton("کارت اضطراری") { onNavigate(Destination.EMERGENCY) }
        SecondaryButton("تنظیمات مدیر") { onNavigate(Destination.MANAGER_PIN) }
    }
}

@Composable
fun EmergencyScreen(state: EmergencyUiState, onCall: (String) -> Unit, onBack: () -> Unit) {
    Page {
        ScreenTitle("کارت اضطراری")
        InfoCard("اول افت قند را از صفحه «افت قند» شروع کن؛ این کارت برای تماس است.", Tone.WARN)
        if (state.doctorPhone != null) BigButton("تلفن دکتر: ${state.doctorPhone}") { onCall(state.doctorPhone) }
        if (state.familyPhone != null) SecondaryButton("تلفن خانواده: ${state.familyPhone}") { onCall(state.familyPhone) }
        if (state.doctorPhone == null && state.familyPhone == null) {
            InfoCard("شماره‌ها را مدیر در تنظیمات مدیر، بخش کارت اضطراری، وارد می‌کند.", Tone.PLAIN)
        }
        state.doctorOrderFa?.let { InfoCard(it, Tone.PLAIN, titleFa = "دستور فعلی پزشک") }
        SecondaryButton("برگرد به خانه") { onBack() }
    }
}

/** Manager gate. PIN is verified by the caller (local + server rules). */
@Composable
fun ManagerPinScreen(state: ManagerUiState, onUnlock: (String) -> Unit, onBack: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    Page {
        ScreenTitle("تنظیمات مدیر", "این بخش برای مدیر است.")
        BigNumberField(pin, { pin = it }, "رمز مدیر", errorFa = state.pinErrorFa, password = true)
        BigButton(if (state.pinChecking) "در حال بررسی رمز…" else "باز کن", enabled = pin.length >= 4 && !state.pinChecking) {
            onUnlock(pin)
        }
        SecondaryButton("برگرد") { onBack() }
    }
}

@Composable
fun ManagerMenuScreen(onNavigate: (Destination) -> Unit, onLock: () -> Unit) {
    Page {
        ScreenTitle("تنظیمات مدیر", "تنظیمات فقط با حساب مدیر عوض می‌شود.")
        BigButton("دستور فعلی پزشک") { onNavigate(Destination.DOCTOR_ORDER) }
        SecondaryButton("آلارم‌ها و اجازه‌ها") { onNavigate(Destination.ALARMS_PERMISSIONS) }
        SecondaryButton("جفت‌سازی و همگام‌سازی") { onNavigate(Destination.PAIRING) }
        SecondaryButton("پشتیبان و بازیابی") { onNavigate(Destination.BACKUP) }
        SecondaryButton("قفل کن") { onLock() }
    }
}

/**
 * Doctor order editing (manager only). Values arrive pre-filled from
 * settings; saving requires a written reason, validated by the caller.
 * Nothing here changes a dose by itself.
 */
@Composable
fun DoctorOrderScreen(
    state: DoctorOrderUiState,
    onSave: (coefficient: String, threshold: String, basalUnits: String, basalTime: String, reasonFa: String) -> Unit,
    onBack: () -> Unit,
) {
    var coefficient by remember(state.coefficientFa) { mutableStateOf(state.coefficientFa) }
    var threshold by remember(state.correctionThresholdFa) { mutableStateOf(state.correctionThresholdFa) }
    var basalUnits by remember(state.basalUnitsFa) { mutableStateOf(state.basalUnitsFa) }
    var basalTime by remember(state.basalTimeFa) { mutableStateOf(state.basalTimeFa) }
    var reason by remember { mutableStateOf("") }
    Page {
        ScreenTitle("دستور فعلی پزشک")
        InfoCard("فقط وقتی پزشک دستور تازه داده است این‌ها را عوض کن.", Tone.WARN)
        BigNumberField(coefficient, { coefficient = it }, "ضریب غذا", decimal = true)
        BigNumberField(threshold, { threshold = it }, "مرز اصلاحی قند")
        BigNumberField(basalUnits, { basalUnits = it }, "انسولین پایه (واحد)", decimal = true)
        OutlinedTextField(
            value = basalTime, onValueChange = { basalTime = it },
            label = { Text("ساعت انسولین پایه (مثل ۱۱:۰۰)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        OutlinedTextField(
            value = reason, onValueChange = { reason = it },
            label = { Text("دلیل تغییر (لازم است)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        state.errorFa?.let { InfoCard(it, Tone.DANGER) }
        state.savedFa?.let { InfoCard(it, Tone.GOOD) }
        BigButton("ذخیره دستور پزشک", enabled = reason.isNotBlank()) {
            onSave(coefficient, threshold, basalUnits, basalTime, reason)
        }
        SecondaryButton("برگرد") { onBack() }
    }
}

/** Alarm permissions with plain Persian consequences, one fix at a time. */
@Composable
fun AlarmsPermissionsScreen(
    state: PermissionsUiState,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onTestAlarm: () -> Unit,
    onBack: () -> Unit,
) {
    Page {
        ScreenTitle("آلارم‌ها و اجازه‌ها")
        if (state.notificationsGranted) {
            InfoCard("اجازه اعلان داده شده؛ آلارم با برنامه بسته هم می‌آید.", Tone.GOOD)
        } else {
            InfoCard("اجازه اعلان داده نشده؛ آلارم با برنامه بسته نمی‌آید.", Tone.DANGER)
            BigButton("اجازه اعلان بده") { onRequestNotifications() }
        }
        if (state.exactAlarmGranted) {
            InfoCard("آلارم دقیق فعال است؛ سر وقت می‌آید.", Tone.GOOD)
        } else {
            InfoCard("آلارم دقیق فعال نیست؛ ممکن است چند دقیقه دیر بیاید.", Tone.WARN)
            SecondaryButton("فعال کردن آلارم دقیق") { onOpenExactAlarmSettings() }
        }
        if (!state.batteryUnrestricted) {
            InfoCard("برای اینکه گوشی برنامه را نخواباند، مصرف باتری برنامه را «بدون محدودیت» کن.", Tone.WARN)
            SecondaryButton("تنظیم باتری") { onOpenBatterySettings() }
        }
        state.testAlarmFa?.let { InfoCard(it, Tone.PLAIN) }
        SecondaryButton("تست آلارم یک دقیقه دیگر") { onTestAlarm() }
        SecondaryButton("برگرد") { onBack() }
    }
}

/**
 * Pairing: device name + one-time code. The server address field is
 * manager-entered and empty by default — no address ships in source.
 */
@Composable
fun PairingScreen(
    state: PairingUiState,
    onPair: (serverAddress: String, deviceName: String, code: String) -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
) {
    var address by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var confirmDisconnect by remember { mutableStateOf(false) }
    Page {
        ScreenTitle("جفت‌سازی و همگام‌سازی")
        if (state.connected) {
            InfoCard(
                "وصل به سرور خانواده است." +
                    (state.deviceNameFa?.let { " نام این گوشی: $it." } ?: "") +
                    (state.lastSyncFa?.let { " آخرین همگام‌سازی: $it." } ?: " هنوز همگام‌سازی موفقی ثبت نشده."),
                Tone.GOOD,
            )
            BigButton("همین حالا همگام کن", enabled = !state.busy) { onSyncNow() }
            if (!confirmDisconnect) {
                SecondaryButton("قطع اتصال از سرور خانواده") { confirmDisconnect = true }
            } else {
                InfoCard("با قطع اتصال، دفتر روی گوشی و سرور هر دو می‌مانند و برنامه در حالت محلی ادامه می‌دهد.", Tone.WARN)
                BigButton("بله، قطع کن", danger = true) { onDisconnect() }
                SecondaryButton("نه، وصل بماند") { confirmDisconnect = false }
            }
        } else {
            InfoCard("نام این گوشی را بنویس تا روی سرور معلوم باشد کدام گوشی است. کد یک‌بارمصرف را وارد کن.", Tone.PLAIN)
            OutlinedTextField(
                value = address, onValueChange = { address = it },
                label = { Text("آدرس سرور خانواده (https)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            OutlinedTextField(
                value = deviceName, onValueChange = { deviceName = it },
                label = { Text("نام این گوشی") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            BigNumberField(code, { code = it }, "کد یک‌بارمصرف جفت‌سازی")
            state.errorFa?.let { InfoCard(it, Tone.DANGER) }
            state.messageFa?.let { InfoCard(it, Tone.GOOD) }
            BigButton(
                if (state.busy) "در حال جفت‌سازی…" else "این گوشی را جفت کن",
                enabled = address.isNotBlank() && deviceName.isNotBlank() && code.isNotBlank() && !state.busy,
            ) { onPair(address.trim(), deviceName.trim(), code) }
        }
        SecondaryButton("برگرد") { onBack() }
    }
}

/** Analysis is a request + a readable answer; it never changes a dose. */
@Composable
fun AnalysisScreen(state: AnalysisUiState, onRequest: () -> Unit, onBack: () -> Unit) {
    Page {
        ScreenTitle("تحلیل")
        InfoCard(state.statusFa, Tone.PLAIN)
        state.resultFa?.let { InfoCard(it, Tone.ACCENT, titleFa = "نتیجه تحلیل") }
        InfoCard("تحلیل فقط پیشنهاد است؛ دوز را عوض نمی‌کند. تغییر دستور فقط با پزشک و مدیر است.", Tone.WARN)
        BigButton(if (state.busy) "در حال آماده‌سازی…" else "درخواست تحلیل تازه", enabled = !state.busy) { onRequest() }
        SecondaryButton("برگرد") { onBack() }
    }
}

@Composable
fun BackupScreen(
    messageFa: String?,
    busy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onBack: () -> Unit,
) {
    Page {
        ScreenTitle("پشتیبان و بازیابی")
        InfoCard("پشتیبان را در فایلی که خودت انتخاب می‌کنی ذخیره می‌کند. بازیابی، دفتر فعلی را بدون تأیید تو عوض نمی‌کند.", Tone.PLAIN)
        messageFa?.let { InfoCard(it, Tone.GOOD) }
        BigButton("ساختن پشتیبان", enabled = !busy) { onExportBackup() }
        SecondaryButton("بازیابی از فایل", enabled = !busy) { onImportBackup() }
        SecondaryButton("برگرد") { onBack() }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun PairingPreview() {
    DiabetesTheme {
        PairingScreen(PairingUiState(), onPair = { _, _, _ -> }, onSyncNow = {}, onDisconnect = {}, onBack = {})
    }
}
