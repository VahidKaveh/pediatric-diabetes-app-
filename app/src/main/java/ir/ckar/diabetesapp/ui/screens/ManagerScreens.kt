package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.domain.faNum
import ir.ckar.diabetesapp.ui.AnalysisUiState
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.DoctorOrderUiState
import ir.ckar.diabetesapp.ui.EducationUiState
import ir.ckar.diabetesapp.ui.EmergencyUiState
import ir.ckar.diabetesapp.ui.ManagerUiState
import ir.ckar.diabetesapp.ui.PairingUiState
import ir.ckar.diabetesapp.ui.PermissionsUiState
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
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/** «بیشتر»: compact grouped cards (test65). Non-security items
 * open without the manager PIN; only «تنظیمات مدیر» (doctor order,
 * pairing, backup, emergency edit) stays behind the PIN. */
@Composable
fun MoreScreen(onNavigate: (Destination) -> Unit) {
    Page {
        ScreenTitle("بیشتر")
        BigButton("کارت اضطراری", iconRes = R.drawable.ic_phone) {
            onNavigate(Destination.EMERGENCY)
        }
        MoreGroup("آموزش و راهنما") {
            MoreRow("آموزش ساده", R.drawable.ic_book) {
                onNavigate(Destination.EDUCATION)
            }
            MoreRow("راهنمای سریع مادر", R.drawable.ic_book) {
                onNavigate(Destination.MOTHER_GUIDE)
            }
            MoreRow("راهنمای مدیر", R.drawable.ic_book) {
                onNavigate(Destination.MANAGER_GUIDE)
            }
            MoreRow("ویجت و ساعت هوشمند", R.drawable.ic_info) {
                onNavigate(Destination.WIDGET_GUIDE)
            }
        }
        MoreGroup("گزارش و پیام") {
            MoreRow("گزارش پزشک", R.drawable.ic_report) {
                onNavigate(Destination.REPORT)
            }
            MoreRow("توضیح تغییر مقدار انسولین", R.drawable.ic_info) {
                onNavigate(Destination.TITRATION)
            }
            MoreRow("پیام خانواده", R.drawable.ic_info) {
                onNavigate(Destination.FAMILY_MESSAGES)
            }
            MoreRow("یادگیری و تحلیل", R.drawable.ic_info) {
                onNavigate(Destination.ANALYSIS)
            }
        }
        MoreGroup("آلارم‌ها") {
            MoreRow("ساعت‌ها و کلیدهای یادآوری", R.drawable.ic_clock) {
                onNavigate(Destination.ALARM_TIMES)
            }
            MoreRow("اجازه‌های آلارم و اعلان", R.drawable.ic_alarm) {
                onNavigate(Destination.ALARMS_PERMISSIONS)
            }
        }
        MoreGroup("ظاهر و ابزار") {
            MoreRow("رنگ و ظاهر برنامه", R.drawable.ic_settings) {
                onNavigate(Destination.APPEARANCE)
            }
        }
        MoreGroup("مدیر") {
            MoreRow("تنظیمات مدیر", R.drawable.ic_lock) {
                onNavigate(Destination.MANAGER_PIN)
            }
        }
    }
}

@Composable
private fun MoreGroup(
    titleFa: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                titleFa,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            content()
        }
    }
}

@Composable
private fun MoreRow(
    labelFa: String,
    iconRes: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .semantics { contentDescription = labelFa },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(iconRes), contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            labelFa, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun EmergencyScreen(state: EmergencyUiState, onCall: (String) -> Unit, onBack: () -> Unit) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد به خانه", iconRes = R.drawable.ic_home) { onBack() }
        },
    ) {
        ScreenTitle("کارت اضطراری")
        InfoCard("اول افت قند را از صفحه «افت قند» شروع کن؛ این کارت برای تماس است.", Tone.WARN, alwaysExpanded = true)
        state.doctorName?.let { InfoCard("نام پزشک: $it", Tone.ACCENT, alwaysExpanded = true) }
        if (state.doctorPhone != null) BigButton("تلفن دکتر: ${state.doctorPhone}", iconRes = R.drawable.ic_phone) { onCall(state.doctorPhone) }
        if (state.familyPhone != null) SecondaryButton("تلفن خانواده: ${state.familyPhone}", iconRes = R.drawable.ic_phone) { onCall(state.familyPhone) }
        state.hospital?.let { InfoCard("بیمارستان: $it", Tone.ACCENT, alwaysExpanded = true) }
        state.notes?.let { InfoCard(it, Tone.ACCENT, titleFa = "یادداشت اضطراری", alwaysExpanded = true) }
        if (state.doctorPhone == null && state.familyPhone == null) {
            InfoCard("شماره‌ها را مدیر در تنظیمات مدیر، بخش کارت اضطراری، وارد می‌کند.", Tone.ACCENT, alwaysExpanded = true)
        }
        state.doctorOrderFa?.let { InfoCard(it, Tone.ACCENT, titleFa = "دستور فعلی پزشک", alwaysExpanded = true) }
    }
}

/** Simple education, most important first. Short cards with «خواندم» tracking. */
@Composable
fun EducationScreen(
    onBack: () -> Unit,
    state: EducationUiState = EducationUiState(),
    onMarkRead: (String) -> Unit = {},
) {
    val allLessons = ir.ckar.diabetesapp.domain.EDUCATION_LESSONS_FA
    val lessons = remember(state.highlightedLessonId) {
        val hi = state.highlightedLessonId
        if (hi == null) allLessons
        else allLessons.sortedBy { if (it.id == hi) 0 else 1 }
    }
    val readCount = allLessons.count { it.id in state.readIds }
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle(
            "آموزش ساده",
            if (state.profileLabelFa.isNotBlank()) {
                "برای ${state.profileLabelFa} — ${faNum(readCount)} از ${faNum(allLessons.size)} درس خوانده شده"
            } else {
                "${faNum(readCount)} از ${faNum(allLessons.size)} درس خوانده شده"
            },
        )
        state.legacyNoteFa?.let { note ->
            InfoCard(
                note,
                Tone.ACCENT,
                titleFa = "آموزش‌های نسخه قبل",
                alwaysExpanded = true,
            )
        }
        lessons.forEach { lesson ->
            val isRead = lesson.id in state.readIds
            val isHighlighted = lesson.id == state.highlightedLessonId
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        isHighlighted -> MaterialTheme.colorScheme.primaryContainer
                        isRead -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surface
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            lesson.titleFa,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (isRead) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_check_circle),
                                    contentDescription = "خوانده شد",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "خوانده شد",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (lesson.keyActionFa.isNotBlank()) {
                        Text(
                            lesson.keyActionFa,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        lesson.bodyFa,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!isRead) {
                        SecondaryButton(
                            "خواندم",
                            iconRes = R.drawable.ic_check_circle,
                            modifier = Modifier.fillMaxWidth().testTag("lesson_read_${lesson.id}"),
                        ) { onMarkRead(lesson.id) }
                    }
                }
            }
        }
    }
}

/** How to put the widget on the home screen and get alarms on a
 * paired watch. The watch has no separate app: it mirrors this
 * phone's notifications when the watch app allows this app. */
@Composable
fun WidgetGuideScreen(onBack: () -> Unit) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("ویجت و ساعت هوشمند", "قدم‌ها را به ترتیب برو.")
        InfoCard(
            "۱. روی صفحه اصلی گوشی، جای خالی را نگه دار.\n" +
                "۲. «ویجت‌ها» را بزن.\n" +
                "۳. در فهرست، برنامه دیابت را پیدا کن و ویجت «قدم بعدی» را نگه دار و روی صفحه بگذار.\n" +
                "۴. اگر اندازه یا رنگ خواست، انتخاب کن و تأیید بزن.",
            Tone.ACCENT, titleFa = "ویجت روی صفحه اصلی گوشی",
            alwaysExpanded = true,
        )
        InfoCard(
            "ساعت برنامه جدا ندارد؛ اعلان‌های همین گوشی را نشان می‌دهد.\n" +
                "۱. برنامه ساعت روی گوشی را باز کن.\n" +
                "۲. بخش اعلان‌ها را باز کن.\n" +
                "۳. برنامه دیابت را روشن کن تا آلارم‌ها روی ساعت هم بیایند.\n" +
                "۴. در تنظیمات گوشی هم اجازه اعلان برنامه دیابت باید روشن باشد.",
            Tone.ACCENT, titleFa = "آلارم روی ساعت هوشمند",
            alwaysExpanded = true,
        )
        InfoCard(
            "اگر ویجت در فهرست نبود، اول برنامه را یک بار باز کن و بعد دوباره فهرست ویجت‌ها را نگاه کن.",
            Tone.WARN, titleFa = "اگر پیدا نشد",
            alwaysExpanded = true,
        )
    }
}

/** Manager gate. PIN is verified by the caller (local + server rules). */
@Composable
fun ManagerPinScreen(state: ManagerUiState, onUnlock: (String, String) -> Unit, onBack: () -> Unit) {
    var pin by remember(state.pinIsNew) { mutableStateOf("") }
    var confirm by remember(state.pinIsNew) { mutableStateOf("") }
    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    when {
                        state.pinChecking -> "در حال بررسی رمز…"
                        state.pinIsNew -> "ثبت رمز تازه"
                        else -> "باز کن"
                    },
                    enabled = pin.length >= (if (state.pinIsNew) 6 else 4) &&
                        (!state.pinIsNew || confirm == pin) && !state.pinChecking,
                    iconRes = R.drawable.ic_lock,
                    modifier = Modifier.weight(1.6f),
                ) { onUnlock(pin, confirm) }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle(
            if (state.pinIsNew) "ساخت رمز مدیر" else "تنظیمات مدیر",
            if (state.pinIsNew) "برای ورود به بخش مدیر، یک رمز تازه بساز." else "این بخش برای مدیر است.",
        )
        BigNumberField(pin, { pin = it },
            if (state.pinIsNew) "رمز تازه مدیر (حداقل ۶ رقم)" else "رمز مدیر",
            errorFa = state.pinErrorFa, password = true)
        if (state.pinIsNew) {
            BigNumberField(confirm, { confirm = it }, "تکرار رمز تازه", password = true)
            InfoCard(
                "این رمز روی همین گوشی می‌ماند. اگر فراموش شود، راه بازیابی داخل برنامه نیست؛ آن را جای امنی نگه دار.",
                Tone.WARN,
                alwaysExpanded = true,
            )
        }
    }
}

@Composable
fun ManagerMenuScreen(onNavigate: (Destination) -> Unit, onLock: () -> Unit) {
    Page {
        ScreenTitle("تنظیمات مدیر", "دستور پزشک و تنظیم‌های حساس این‌جا با رمز عوض می‌شود.")
        BigButton("دستور فعلی پزشک", iconRes = R.drawable.ic_book) { onNavigate(Destination.DOCTOR_ORDER) }
        SecondaryButton("کارت اضطراری", iconRes = R.drawable.ic_phone) { onNavigate(Destination.EMERGENCY_EDIT) }
        SecondaryButton("جفت‌سازی و همگام‌سازی", iconRes = R.drawable.ic_sync) { onNavigate(Destination.PAIRING) }
        SecondaryButton("پشتیبان و بازیابی", iconRes = R.drawable.ic_backup) { onNavigate(Destination.BACKUP) }
        SecondaryButton("قفل کن", iconRes = R.drawable.ic_lock) { onLock() }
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
    onApplyTitration: (String) -> Unit = {},
    onBack: () -> Unit,
) {
    var coefficient by remember(state.coefficientFa) { mutableStateOf(state.coefficientFa) }
    var threshold by remember(state.correctionThresholdFa) { mutableStateOf(state.correctionThresholdFa) }
    var basalUnits by remember(state.basalUnitsFa) { mutableStateOf(state.basalUnitsFa) }
    var basalTime by remember(state.basalTimeFa) { mutableStateOf(state.basalTimeFa) }
    var reason by remember { mutableStateOf("") }
    var showTimePicker by remember { mutableStateOf(false) }
    if (showTimePicker) {
        TimeFaPickerDialog(
            titleFa = "ساعت انسولین پایه",
            initialHhMm = normalizeDigits(basalTime),
            onDismiss = { showTimePicker = false },
            onConfirm = { basalTime = it; showTimePicker = false },
        )
    }
    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    "ذخیره دستور پزشک", enabled = reason.isNotBlank(),
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f),
                ) { onSave(coefficient, threshold, basalUnits, basalTime, reason) }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("دستور فعلی پزشک")
        InfoCard("فقط وقتی پزشک دستور تازه داده است این‌ها را عوض کن.", Tone.WARN, alwaysExpanded = true)
        if (state.ruleFa.isNotBlank()) InfoCard(state.ruleFa, Tone.ACCENT, titleFa = "قانون پلکانی پزشک", summaryFa = "قانون پزشک را این‌جا ببین.")
        state.proposals.forEach { proposal ->
            /* test57: deterministic doctor rules apply
               automatically (server-validated) and notify; there
               is no manager apply/confirm step anymore. */
            InfoCard(
                proposal.reasonFa +
                    "\nاین تغییر طبق دستور پزشک خودکار اعمال می‌شود " +
                    "و خبرش به هر دو گوشی می‌رسد؛ تأیید مدیر لازم نیست.",
                Tone.WARN, titleFa = proposal.titleFa,
                alwaysExpanded = true,
            )
        }
        BigNumberField(coefficient, { coefficient = it }, "ضریب غذا", decimal = true)
        BigNumberField(threshold, { threshold = it }, "مرز اصلاحی قند")
        BigNumberField(basalUnits, { basalUnits = it }, "انسولین پایه (واحد)", decimal = true)
        SecondaryButton(
            "ساعت انسولین پایه: ${faDigits(normalizeDigits(basalTime))}",
            iconRes = R.drawable.ic_clock,
        ) { showTimePicker = true }
        OutlinedTextField(
            value = reason, onValueChange = { reason = it },
            label = { Text("دلیل تغییر (لازم است)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        state.errorFa?.let { InfoCard(it, Tone.DANGER) }
        state.savedFa?.let { InfoCard(it, Tone.GOOD) }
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
    onOpenFullScreenSettings: () -> Unit = {},
    onOpenDndSettings: () -> Unit = {},
) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("آلارم‌ها و اجازه‌ها")
        if (state.notificationsGranted) {
            InfoCard("اجازه اعلان داده شده است. این به‌تنهایی رسیدن و صدای آلارم را تضمین نمی‌کند؛ بقیه اجازه‌ها و تست پایین را هم ببین.", Tone.GOOD, alwaysExpanded = true)
        } else {
            InfoCard("اجازه اعلان داده نشده؛ آلارم با برنامه بسته نمی‌آید.", Tone.DANGER)
            BigButton("اجازه اعلان بده", iconRes = R.drawable.ic_alarm) { onRequestNotifications() }
        }
        if (state.exactAlarmGranted) {
            InfoCard("آلارم دقیق فعال است؛ زمان‌بندی دقیق مجاز است، ولی تحویل نهایی به گوشی و بقیه اجازه‌ها هم بستگی دارد.", Tone.GOOD, alwaysExpanded = true)
        } else {
            InfoCard("آلارم دقیق فعال نیست؛ ممکن است چند دقیقه دیر بیاید.", Tone.WARN)
            SecondaryButton("فعال کردن آلارم دقیق", iconRes = R.drawable.ic_clock) { onOpenExactAlarmSettings() }
        }
        if (!state.batteryUnrestricted) {
            InfoCard("برای اینکه گوشی برنامه را نخواباند، مصرف باتری برنامه را «بدون محدودیت» کن.", Tone.WARN)
            SecondaryButton("تنظیم باتری") { onOpenBatterySettings() }
        }
        if (state.fullScreenGranted) {
            InfoCard("آلارم تمام‌صفحه فعال است؛ اجازه بازشدن روی صفحه قفل هست، ولی نمایش نهایی را تست آلارم مشخص می‌کند.", Tone.GOOD, alwaysExpanded = true)
        } else {
            InfoCard("آلارم تمام‌صفحه فعال نیست؛ آلارم فقط به صورت اعلان می‌آید و ممکن است دیده نشود.", Tone.WARN)
            SecondaryButton("فعال کردن آلارم تمام‌صفحه", iconRes = R.drawable.ic_alarm) { onOpenFullScreenSettings() }
        }
        if (state.dndAccessGranted) {
            InfoCard("اجازه مزاحم نشوید داده شده است؛ عبور از سایلنت مجاز است، ولی صدای نهایی به تنظیم صدای گوشی هم بستگی دارد.", Tone.GOOD, alwaysExpanded = true)
        } else {
            InfoCard("اجازه مزاحم نشوید داده نشده؛ در حالت مزاحم نشوید ممکن است صدای آلارم نیاید. در صفحه بعد برنامه دیابت را روشن کن.", Tone.WARN)
            SecondaryButton("اجازه صدای آلارم در مزاحم نشوید", iconRes = R.drawable.ic_alarm) { onOpenDndSettings() }
        }
        InfoCard(
            "آلارم خودش از روی دفتر تنظیم می‌شود و تا وقتی عدد قند ثبت نشود، " +
                "پایه زده نشود یا انسولین تأیید نشود، پیگیری‌اش تکرار می‌شود. " +
                "روی ساعت هوشمند جفت‌شده با همین گوشی هم می‌آید؛ اگر نیامد، " +
                "در برنامه ساعت روی گوشی اجازه اعلان «برنامه دیابت» را بده. " +
                "عدد قند را می‌شود از خود اعلان یا ساعت هم ثبت کرد.",
            Tone.ACCENT,
        )
        InfoCard(
            "جمع‌بندی: اجازه اعلان، آلارم دقیق، تمام‌صفحه و عبور از مزاحم نشوید هر کدام جدا هستند؛ هیچ‌کدام به‌تنهایی رسیدن، زمان یا صدای آلارم را تضمین نمی‌کند. نتیجه واقعی فقط با تست آلارم روی همین گوشی معلوم می‌شود.",
            Tone.WARN, titleFa = "هیچ اجازه‌ای به‌تنهایی کافی نیست",
            alwaysExpanded = true,
        )
        state.testAlarmFa?.let {
            InfoCard(it, Tone.ACCENT, titleFa = "نتیجه تست آلارم",
                alwaysExpanded = true)
        }
        SecondaryButton("تست آلارم یک دقیقه دیگر", iconRes = R.drawable.ic_alarm) { onTestAlarm() }
    }
}

/**
 * Pairing: device name + one-time code. The server address field is
 * manager-entered and empty by default — no address ships in source.
 */
@Composable
fun PairingScreen(
    state: PairingUiState,
    onPair: (
        serverAddress: String, alternateAddress: String,
        deviceName: String, code: String,
    ) -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
    onRetryFailed: (String?, String) -> Unit = { _, _ -> },
    onDeleteFailed: (String) -> Unit = {},
) {
    var address by remember(state.savedEndpoint) {
        mutableStateOf(state.savedEndpoint)
    }
    var alternateAddress by remember(state.savedAlternateEndpoint) {
        mutableStateOf(state.savedAlternateEndpoint)
    }
    var deviceName by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    var pairingValidationFa by remember { mutableStateOf<String?>(null) }
    Page(
        bottomBar = {
            if (state.connected) {
                BigButton(
                    if (state.busy) "در حال همگام‌سازی…" else "همین حالا همگام کن",
                    enabled = !state.busy, loading = state.busy,
                    iconRes = R.drawable.ic_sync,
                ) { onSyncNow() }
            } else {
                BigButton(
                    if (state.busy) "در حال جفت‌سازی…" else "این گوشی را جفت کن",
                    enabled = !state.busy, loading = state.busy,
                    iconRes = R.drawable.ic_sync,
                ) {
                    pairingValidationFa = when {
                        address.isBlank() -> "اول آدرس سرور خانواده را بنویس."
                        deviceName.isBlank() -> "نام این گوشی را بنویس."
                        code.isBlank() -> "کد یک‌بارمصرف جفت‌سازی را بنویس."
                        else -> null
                    }
                    if (pairingValidationFa == null) {
                        onPair(address.trim(), alternateAddress.trim(), deviceName.trim(), code)
                    }
                }
            }
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("جفت‌سازی و همگام‌سازی")
        if (state.busy) {
            InfoCard("در حال انجام است؛ این صفحه را نبند.", Tone.ACCENT,
                titleFa = "در حال همگام‌سازی…")
        }
        state.errorFa?.let { InfoCard(it, Tone.DANGER, titleFa = "همگام‌سازی نشد", alwaysExpanded = true) }
        pairingValidationFa?.let { InfoCard(it, Tone.WARN, titleFa = "یک چیز کم است", alwaysExpanded = true) }
        state.messageFa?.let {
            if (!state.busy) InfoCard(it, Tone.GOOD, titleFa = "وضعیت همگام‌سازی", alwaysExpanded = true)
        }
        if (state.failedItems.isNotEmpty()) {
            InfoCard(
                "این ثبت‌ها روی گوشی ذخیره‌اند و پاک نشده‌اند؛ فقط هنوز به سرور نرسیده‌اند. برای هر کدام «تلاش دوباره» را بزن. اگر باز نشد، به مدیر بگو. انسولین را دوباره نزن.",
                Tone.WARN,
                titleFa = "ثبت‌های ذخیره‌نشده (${faDigits(state.failedItems.size.toString())})",
                alwaysExpanded = true,
            )
            if (state.failedItems.size > 1) {
                SecondaryButton(
                    "تلاش دوباره برای همه",
                    enabled = !state.busy,
                    iconRes = R.drawable.ic_sync,
                ) { onRetryFailed(null, "") }
            }
            state.failedItems.forEach { item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(item.titleFa, style = MaterialTheme.typography.titleMedium)
                        Text(
                            item.timeFa,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            item.reasonFa,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                        var dupReason by remember(item.id) {
                            mutableStateOf("")
                        }
                        if (item.needsDuplicateReason) {
                            Text(
                                "سرور این ثبت را نگه داشته چون از " +
                                    "تزریق سریع قبلی زیاد نگذشته بود. " +
                                    "اگر مطمئنی همین یک تزریق بوده، " +
                                    "دلیلش را بنویس؛ مثلاً: اصلاحی با " +
                                    "میان‌وعده یکجا شد.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedTextField(
                                value = dupReason,
                                onValueChange = { dupReason = it },
                                label = { Text("دلیل ادامه (لازم است)") },
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(min = 64.dp),
                            )
                        }
                        SecondaryButton(
                            "تلاش دوباره",
                            enabled = !state.busy &&
                                (!item.needsDuplicateReason ||
                                    dupReason.trim().length >= 2),
                            iconRes = R.drawable.ic_sync,
                        ) { onRetryFailed(item.id, dupReason) }
                        if (confirmDeleteId == item.id) {
                            Text("این ثبت اشتباه حذف شود؟ روی سرور نیست.")
                            BigButton("بله، حذف کن", danger = true,
                                enabled = !state.busy) {
                                confirmDeleteId = null; onDeleteFailed(item.id)
                            }
                            SecondaryButton("نه، نگه دار") {
                                confirmDeleteId = null
                            }
                        } else {
                            SecondaryButton(
                                "حذف این ثبت اشتباه",
                                enabled = !state.busy,
                            ) { confirmDeleteId = item.id }
                        }
                    }
                }
            }
        }
        if (state.connected) {
            InfoCard(
                "وصل به سرور خانواده است." +
                    (state.deviceNameFa?.let { " نام این گوشی: $it." } ?: "") +
                    (state.lastSyncFa?.let { " آخرین همگام‌سازی: $it." } ?: " هنوز همگام‌سازی موفقی ثبت نشده."),
                Tone.GOOD,
            )
            if (!confirmDisconnect) {
                SecondaryButton("قطع اتصال از سرور خانواده",
                    enabled = !state.busy) { confirmDisconnect = true }
            } else {
                InfoCard("با قطع اتصال، دفتر روی گوشی و سرور هر دو می‌مانند و برنامه در حالت محلی ادامه می‌دهد. دسترسی این گوشی روی سرور با این کار باطل نمی‌شود؛ برای باطل‌کردنش مدیر سرور باید دستگاه را همان‌جا باطل کند.", Tone.WARN, titleFa = "قطع اتصال یعنی چه؟", summaryFa = "دفتر روی گوشی و سرور هر دو می‌مانند.")
                BigButton("بله، قطع کن", danger = true,
                    enabled = !state.busy) { onDisconnect() }
                SecondaryButton("نه، وصل بماند") { confirmDisconnect = false }
            }
        } else {
            InfoCard("نام این گوشی را بنویس تا روی سرور معلوم باشد کدام گوشی است. کد یک‌بارمصرف را وارد کن. اگر مدیر سرور آدرس دومی برای مسیر جایگزین داده، آن را هم بنویس تا اگر مسیر اول روی این اینترنت بسته بود، برنامه خودش از مسیر دوم وصل شود.", Tone.ACCENT, titleFa = "چطور جفت کنم؟", summaryFa = "نام گوشی و کد یک‌بارمصرف را بنویس؛ آدرس دوم اختیاری است.")
            OutlinedTextField(
                value = address, onValueChange = { address = it },
                label = { Text("آدرس سرور خانواده (https)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            OutlinedTextField(
                value = alternateAddress,
                onValueChange = { alternateAddress = it },
                label = { Text("آدرس دوم سرور (اختیاری، مسیر جایگزین)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            OutlinedTextField(
                value = deviceName, onValueChange = { deviceName = it },
                label = { Text("نام این گوشی") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            var showCode by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = code, onValueChange = { code = it },
                label = { Text("کد یک‌بارمصرف جفت‌سازی") },
                visualTransformation = if (showCode) {
                    androidx.compose.ui.text.input
                        .VisualTransformation.None
                } else {
                    androidx.compose.ui.text.input
                        .PasswordVisualTransformation()
                },
                supportingText = {
                    Text("کد حرف و عدد دارد؛ همان‌طور که مدیر سرور داده بنویس.")
                },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization =
                        androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                    keyboardType =
                        androidx.compose.ui.text.input.KeyboardType.Ascii,
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            SecondaryButton(
                if (showCode) "پوشاندن کد" else "نمایش موقت کد",
            ) { showCode = !showCode }
        }
    }
}

/** Manager «یادگیری و تحلیل» screen with explicit consent toggle,
 * transparent data explanation, and confirmed revoke/clear flow. */
@Composable
private fun LearningSwitchRow(
    labelFa: String, checked: Boolean, enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            labelFa, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(
            checked = checked, onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.semantics {
                contentDescription = labelFa
            },
        )
    }
}

@Composable
fun AnalysisScreen(
    state: AnalysisUiState,
    onRequest: () -> Unit,
    onBack: () -> Unit,
    onToggleAiEnabled: (Boolean) -> Unit = {},
    onRevokeAndClear: () -> Unit = {},
    onLearningSetting: (String, Boolean) -> Unit = { _, _ -> },
    onSuggestionDecision: (String, Boolean) -> Unit = { _, _ -> },
) {
    var confirmRevoke by remember { mutableStateOf(false) }

    if (confirmRevoke) {
        AlertDialog(
            onDismissRequest = { confirmRevoke = false },
            title = { Text("قطع رضایت و پاک کردن تحلیل؟") },
            text = {
                Text(
                    "کلید یادگیری و تحلیل خاموش می‌شود، نتیجه ذخیره‌شده روی گوشی پاک می‌شود، " +
                        "و درخواست پاک کردن تحلیل برای سرور نیز ثبت می‌شود.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRevoke = false
                        onRevokeAndClear()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_revoke_analysis"),
                ) {
                    Text("بله، قطع کن و پاک کن")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmRevoke = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("انصراف")
                }
            },
        )
    }

    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    if (state.busy) "در حال آماده‌سازی…" else "درخواست تحلیل تازه",
                    enabled = !state.busy && state.aiEnabled,
                    iconRes = R.drawable.ic_info,
                    modifier = Modifier.weight(1.6f),
                ) { onRequest() }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("تحلیل ساده", "برای فهم خانواده؛ جدا از گزارش پزشک")
        InfoCard(
            "تحلیل، چند جمله ساده درباره قندهاست؛ جدول نیست. " +
                "جدول‌های دقیق فقط در «گزارش پزشک» هستند. " +
                "با روشن‌کردن رضایت، فقط جمع‌بندی‌های ناشناس ۳۰ روز اخیر " +
                "به سرویس هوش مصنوعیِ سرور خانواده (ارائه‌دهنده‌ای که مدیر سرور تنظیم کرده) فرستاده می‌شود: " +
                "برای هر وعده تعداد مشاهده، میانگین قند شروع و پایان، میانگین مانده و شمار پایان‌های بالا و پایین؛ " +
                "جمع‌بندی ناشتا، قبل خواب و چک شب؛ شمار افت‌های ۳۰ روز؛ و پارامترهای یادگرفته‌شده برنامه. " +
                "نام، تاریخ، نام غذا، متن آزاد و پیام‌های خانواده فرستاده نمی‌شود و تحلیل دوز را عوض نمی‌کند.",
            Tone.ACCENT,
            titleFa = "تحلیل چیست؟",
            alwaysExpanded = true,
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "یادگیری و تحلیل هوشمند",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (state.aiEnabled) {
                            state.aiConsentAtFa?.let { "فعال با رضایت مدیر ($it)" }
                                ?: "فعال با رضایت مدیر"
                        } else {
                            "خاموش — هیچ خلاصه‌ای برای تحلیل سرور ارسال نمی‌شود"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.aiEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) onToggleAiEnabled(true)
                        else confirmRevoke = true
                    },
                    enabled = !state.busy,
                    modifier = Modifier
                        .semantics {
                            contentDescription = "روشن یا خاموش کردن یادگیری و تحلیل هوشمند"
                        }
                        .testTag("ai_consent_switch"),
                )
            }
        }
        state.errorFa?.let { InfoCard(it, Tone.DANGER, alwaysExpanded = true) }
        state.messageFa?.let { InfoCard(it, Tone.GOOD, alwaysExpanded = true) }
        InfoCard(
            state.statusFa,
            if (state.aiPending) Tone.WARN else Tone.ACCENT,
            titleFa = "وضعیت",
            alwaysExpanded = true,
        )
        state.resultFa?.let {
            InfoCard(it, Tone.ACCENT, titleFa = "نتیجه ساده تحلیل", alwaysExpanded = true)
        }
        // test34: structured suggestions with manager decision.
        state.suggestions.forEach { suggestion ->
            InfoCard(
                suggestion.textFa +
                    when (suggestion.status) {
                        "accepted" -> "\nثبت شده: با پزشک مطرح می‌کنم."
                        "rejected" -> "\nرد شده است."
                        else -> ""
                    },
                Tone.ACCENT, titleFa = "نکته برای پزشک",
                alwaysExpanded = true,
            )
            if (suggestion.status == "pending") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryButton(
                        "با پزشک مطرح می‌کنم",
                        modifier = Modifier.weight(1f),
                    ) { onSuggestionDecision(suggestion.id, true) }
                    SecondaryButton(
                        "رد", modifier = Modifier.weight(1f),
                    ) { onSuggestionDecision(suggestion.id, false) }
                }
            }
        }
        // test34: learning switches (manager only screen).
        InfoCard(
            "یادگیری فقط وقتی روی دوز میان‌وعده اثر می‌گذارد که پزشک تأیید کرده باشد و مدیر آن را روشن کند؛ دوز از فرمول پزشک بیشتر نمی‌شود.",
            Tone.ACCENT, titleFa = "تنظیم یادگیری",
            alwaysExpanded = true,
        )
        LearningSwitchRow(
            "یادگیری روشن است", state.learningEnabled, !state.busy,
        ) { onLearningSetting("enabled", it) }
        LearningSwitchRow(
            "پزشک یادگیری را تأیید کرده است",
            state.learningDoctorConfirmed, !state.busy,
        ) { onLearningSetting("doctorConfirmed", it) }
        LearningSwitchRow(
            "پیشنهاد یادگیری روی دوز میان‌وعده اعمال شود",
            state.learningApplyToDose,
            enabled = !state.busy && state.learningEnabled &&
                state.learningDoctorConfirmed,
        ) { onLearningSetting("applyToDose", it) }
        SecondaryButton(
            "قطع رضایت و پاک کردن تحلیل",
            iconRes = R.drawable.ic_warning,
            modifier = Modifier.fillMaxWidth().testTag("revoke_analysis_button"),
        ) { confirmRevoke = true }
        InfoCard(
            "تحلیل دوز را عوض نمی‌کند؛ تغییر دستور فقط با پزشک است.",
            Tone.WARN,
            alwaysExpanded = true,
        )
    }
}

@Composable
fun BackupScreen(
    messageFa: String?,
    busy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onBack: () -> Unit,
    backupSettingsAvailable: Boolean = false,
    onApplyBackupSettings: () -> Unit = {},
) {
    Page(
        bottomBar = {
            BigButton(
                "ساختن پشتیبان", enabled = !busy, iconRes = R.drawable.ic_backup,
            ) { onExportBackup() }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryButton(
                    "بازیابی از فایل", enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { onImportBackup() }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("پشتیبان و بازیابی")
        InfoCard(
            "پشتیبان را در فایلی که خودت انتخاب می‌کنی ذخیره می‌کند. " +
                "بازیابی، ثبت‌های فایل را به دفتر اضافه می‌کند و چیزی را پاک نمی‌کند؛ تکراری‌ها رد می‌شوند.",
            Tone.ACCENT, titleFa = "پشتیبان یعنی چه؟",
            summaryFa = "یک فایل از دفتر می‌سازی؛ بازیابی بدون تأیید تو چیزی را عوض نمی‌کند.",
        )
        messageFa?.let { InfoCard(it, Tone.GOOD, titleFa = "نتیجه") }
        if (backupSettingsAvailable) {
            InfoCard("تنظیمات داخل فایل پشتیبان هنوز اعمال نشده است.", Tone.WARN)
            BigButton("اعمال تنظیمات فایل پشتیبان", enabled = !busy) {
                onApplyBackupSettings()
            }
        }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun PairingPreview() {
    DiabetesTheme {
        PairingScreen(PairingUiState(), onPair = { _, _, _, _ -> }, onSyncNow = {}, onDisconnect = {}, onBack = {})
    }
}
