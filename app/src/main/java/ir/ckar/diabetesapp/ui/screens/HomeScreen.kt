package ir.ckar.diabetesapp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import ir.ckar.diabetesapp.ui.cardBodyFa
import ir.ckar.diabetesapp.ui.theme.GlucoseColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.HomeUiState
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.NextStepUi
import ir.ckar.diabetesapp.ui.ExtraTaskUi
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.Entrance
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.components.tonePalette
import androidx.compose.foundation.BorderStroke
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/**
 * Home = «قدم بعدی» only. Urgent states (hypo in progress, pending
 * insulin confirmation) replace the next-step card; they never stack
 * under it, so the mother always sees exactly one thing to do. The
 * one main action is pinned in the sticky bottom bar; the page
 * itself scrolls.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    onNavigate: (Destination) -> Unit,
    onStartMeal: (MealKind?) -> Unit,
    // False while the migration actions own the sticky bar, so the
    // mother never faces two competing primary buttons.
    showMainAction: Boolean = true,
    onBedtimeSoon: () -> Unit = {},
    onDismissGlucoseAdvice: () -> Unit = {},
    onDismissDailyTip: () -> Unit = {},
    onKetoneNoStrip: () -> Unit = {},
    onOpenLesson: (String) -> Unit = {},
    onAckFamilyMessage: (String) -> Unit = {},
    onReplyFamilyMessage: (String) -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onEnableAlarms: (String) -> Unit = {},
    onSyncNow: () -> Unit = {},
) {
    Page(
        bottomBar = if (!showMainAction) null else {
            {
            when {
                state.hypoInProgress -> BigButton(
                    "ادامه افت قند", danger = true, iconRes = R.drawable.ic_warning,
                ) { onNavigate(Destination.HYPO) }
                state.pendingConfirmFa != null -> BigButton(
                    "ثبت تزریق با زمان", iconRes = R.drawable.ic_check_circle,
                ) { onNavigate(Destination.CONFIRM_PENDING) }
                state.nextStep is NextStepUi.DueNow -> {
                    val step = state.nextStep
                    BigButton(step.actionLabelFa, iconRes = R.drawable.ic_clock) {
                        onNavigate(step.target)
                    }
                }
                state.nextStep is NextStepUi.MealStart -> {
                    val step = state.nextStep
                    BigButton(
                        if (step.meal == MealKind.SNACK) "شروع میان‌وعده"
                        else "شروع غذا و انسولین",
                        iconRes = R.drawable.ic_food,
                    ) { onStartMeal(step.meal) }
                }
                else -> Unit
            }
            }
        },
    ) {
        /* test65: date + small sync button on top. Sync needs no
           manager PIN; the button is enabled only when not synced
           and disabled once synced (domain syncButtonState). */
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                state.dateFa,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onSyncNow,
                enabled = state.syncButtonEnabled,
                modifier = Modifier.heightIn(min = 48.dp)
                    .testTag("home_sync_button"),
            ) {
                Icon(
                    painterResource(R.drawable.ic_sync),
                    contentDescription = null,
                )
                Text(" ${state.syncButtonLabelFa}")
            }
        }
        state.syncErrorFa?.let { errorFa ->
            val clipboard = LocalClipboardManager.current
            var copied by rememberSaveable(errorFa) {
                mutableStateOf(false)
            }
            Card(
                modifier = Modifier.fillMaxWidth()
                    .testTag("home_sync_error_card"),
                colors = CardDefaults.cardColors(
                    containerColor = tonePalette(
                        Tone.WARN, isDarkHome()).container,
                    contentColor = tonePalette(
                        Tone.WARN, isDarkHome()).content,
                ),
                border = BorderStroke(
                    2.dp, tonePalette(Tone.WARN, isDarkHome()).border),
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "همگام‌سازی نشد",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        errorFa,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    state.syncErrorDetailsFa?.let { details ->
                        SecondaryButton(
                            if (copied) "کپی شد" else "کپی جزئیات خطا",
                            iconRes = R.drawable.ic_share,
                            modifier = Modifier.fillMaxWidth()
                                .testTag("copy_sync_error_button"),
                        ) {
                            clipboard.setText(
                                AnnotatedString(details))
                            copied = true
                        }
                    }
                }
            }
        }

        Entrance(0) {
        when {
            state.hypoInProgress -> InfoCard(
                "افت قند ناتمام است. اول همین را تمام کن.",
                Tone.DANGER, titleFa = "ادامه افت قند", alwaysExpanded = true,
            )
            state.pendingConfirmFa != null -> InfoCard(
                state.pendingConfirmFa, Tone.WARN,
                titleFa = "معلوم نیست تزریق شده یا نه",
                alwaysExpanded = true,
            )
            else -> NextStepCard(state.nextStep)
        }
        }

        /* test51: safety due items beyond the main action are
           ALWAYS full cards with their own button — never folded,
           never hidden, even beside hypo/pending cards. */
        state.safetyTasks.forEach { task ->
            SafetyTaskCard(task, onNavigate)
        }
        /* test62: every missing alarm/notification permission is
           shown on Home with its own enable button right under
           its warning — never one-at-a-time, never below the fold
           behind other cards. */
        state.alarmPermissions.forEach { perm ->
            InfoCard(perm.warningFa, Tone.WARN, titleFa = "آلارم‌ها", alwaysExpanded = true)
            BigButton(
                perm.actionFa,
                iconRes = R.drawable.ic_alarm,
                modifier = Modifier.fillMaxWidth()
                    .testTag("home_enable_alarm_${perm.kind}"),
            ) { onEnableAlarms(perm.kind) }
        }
        /* test51: routine due items fold into one «کار دیگر» bar;
           tapping opens them. Nothing safety-related is in here. */
        if (state.foldedTasks.isNotEmpty()) {
            FoldedTasksCard(state.foldedTasks, onNavigate)
        }

        /* U54-01: the update card sits BELOW the safety/main
           action cards — an available update must never push a
           due safety check off the first screen. */
        state.updateAvailableFa?.let { updateFa ->
            InfoCard(updateFa, Tone.ACCENT,
                titleFa = "به‌روزرسانی برنامه", alwaysExpanded = true)
            state.updateDownloadFa?.let { progressFa ->
                Text(progressFa,
                    style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(
                    progress = {
                        (state.updateDownloadPercent ?: 0) / 100f
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BigButton("گرفتن و نصب نسخه تازه",
                iconRes = R.drawable.ic_check_circle) {
                onInstallUpdate()
            }
        }


        AnimatedVisibility(
            visible = state.familyMessage != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
        state.familyMessage?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth().testTag("home_family_msg_card"),
                colors = CardDefaults.cardColors(
                    containerColor = tonePalette(
                        Tone.ACCENT, isDarkHome()).container,
                    contentColor = tonePalette(
                        Tone.ACCENT, isDarkHome()).content,
                ),
                border = BorderStroke(
                    1.dp, tonePalette(Tone.ACCENT, isDarkHome()).border),
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "پیام از ${msg.senderLabelFa} • ساعت ${msg.timeFa} تهران",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        msg.bodyFa,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    msg.replyToBodyFa?.let {
                        Text(
                            "در پاسخ به: «$it»",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SecondaryButton(
                            "دیدم",
                            iconRes = R.drawable.ic_check_circle,
                            modifier = Modifier.weight(1f).testTag("family_msg_ack_button"),
                        ) { onAckFamilyMessage(msg.id) }
                        if (msg.canReply) {
                            SecondaryButton(
                                "پاسخ بده",
                                modifier = Modifier.weight(1f)
                                    .testTag("family_msg_reply_button"),
                            ) { onReplyFamilyMessage(msg.id) }
                        }
                    }
                }
            }
        }

        }
        state.syncWarningFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "ذخیره در سرور",
                alwaysExpanded = true)
        }
        state.syncConflictFa?.let {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("home_sync_conflict_card"),
                colors = CardDefaults.cardColors(
                    containerColor = tonePalette(
                        Tone.WARN, isDarkHome()).container,
                    contentColor = tonePalette(
                        Tone.WARN, isDarkHome()).content,
                ),
                border = BorderStroke(
                    2.dp, tonePalette(Tone.WARN, isDarkHome()).border),
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "تعارض ثبت‌ها",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    SecondaryButton(
                        "بررسی دفتر",
                        iconRes = R.drawable.ic_book,
                        modifier = Modifier.fillMaxWidth().testTag("sync_conflict_review_button"),
                    ) { onNavigate(Destination.LOG) }
                }
            }
        }
        state.injectionWarningFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "فاصله تزریق",
                alwaysExpanded = true)
        }
        state.titrationFa?.let {
            InfoCard(
                it,
                if (state.titrationNeedsManager) Tone.WARN
                else Tone.ACCENT,
                titleFa = state.titrationTitleFa,
                summaryFa = state.titrationSummaryFa,
                alwaysExpanded = true)
            /* test57: deterministic doctor rules apply by
               themselves; the card's action is the full
               explanation (evidence + dates), not a manager
               confirmation. */
            SecondaryButton("توضیح تغییر و قندها", iconRes = R.drawable.ic_info) {
                onNavigate(Destination.TITRATION)
            }
            if (state.titrationNeedsManager) {
                SecondaryButton("بررسی و تأیید مدیر", iconRes = R.drawable.ic_settings) {
                    onNavigate(Destination.DOCTOR_ORDER)
                }
            }
        }
        if (!state.hypoInProgress && state.pendingConfirmFa == null &&
            state.basalReturnFa == null && state.glucoseAdviceFa == null
        ) {
            state.dailyTipFa?.let {
                InfoCard(it, Tone.PLAIN, titleFa = "نکته امروز", alwaysExpanded = true)
                SecondaryButton("خواندم") { onDismissDailyTip() }
            }
        }
        state.basalReturnFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "برگرداندن انسولین پایه",
                alwaysExpanded = true)
            SecondaryButton("تنظیمات مدیر", iconRes = R.drawable.ic_settings) {
                onNavigate(Destination.DOCTOR_ORDER)
            }
        }
        state.glucoseAdviceFa?.let {
            InfoCard(
                it,
                if (state.glucoseAdviceCritical) Tone.DANGER
                else Tone.WARN,
                titleFa = if (state.glucoseAdviceCritical) {
                    "قند خیلی بالاست — همین حالا"
                } else "توجه قند",
                summaryFa = state.glucoseAdviceSummaryFa,
                alwaysExpanded = true)
            if (state.ketonePrompt) {
                SecondaryButton("نوار ندارم") { onKetoneNoStrip() }
                SecondaryButton("آموزش قند بالا و کتون", iconRes = R.drawable.ic_book) {
                    onOpenLesson("ketone-sick")
                }
            }
            SecondaryButton("خواندم، ببند") { onDismissGlucoseAdvice() }
        }

        // Quiet summary: information only, no second decision. The
        // last glucose is big with a labeled status chip (color +
        // word + dot, never color alone).
        Entrance(2) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            "قند امروز — آخرین اندازه",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            state.lastGlucoseFa ?: "هنوز ثبت نشده",
                            style = if (state.lastGlucoseFa != null)
                                MaterialTheme.typography.displayMedium
                            else MaterialTheme.typography.titleLarge,
                        )
                        state.lastGlucoseTimeFa?.let {
                            Text(
                                "ساعت $it",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    GlucoseStatusChip(state.lastGlucoseFa)
                }
                SummaryRow("آخرین انسولین سریع", state.lastRapidFa ?: "هنوز ثبت نشده")
                SummaryRow("انسولین پایه امروز", state.basalTodayFa ?: "هنوز ثبت نشده")
            }
        }
        }

        Entrance(3) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                "ثبت قند", iconRes = R.drawable.ic_droplet,
                modifier = Modifier.weight(1f), minHeight = 68.dp,
            ) { onNavigate(Destination.GLUCOSE) }
            SecondaryButton(
                "غذا و میان‌وعده", iconRes = R.drawable.ic_snack,
                modifier = Modifier.weight(1f), minHeight = 68.dp,
            ) { onStartMeal(null) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                "نشانه افت دارد", iconRes = R.drawable.ic_warning,
                modifier = Modifier.weight(1f), minHeight = 68.dp,
            ) { onNavigate(Destination.HYPO) }
            SecondaryButton(
                "به‌زودی می‌خوابد", iconRes = R.drawable.ic_clock,
                modifier = Modifier.weight(1f), minHeight = 68.dp,
            ) { onBedtimeSoon() }
        }
        }
        }
    }
}

@Composable
private fun GlucoseStatusChip(glucoseFa: String?) {
    val value = glucoseFa?.let { text ->
        text.map { ch ->
            when (ch) {
                in '۰'..'۹' -> '0' + (ch - '۰')
                in '٠'..'٩' -> '0' + (ch - '٠')
                else -> ch
            }
        }.joinToString("").filter { it.isDigit() }.toIntOrNull()
    } ?: return
    val (labelFa, color) = when {
        value < 70 -> "افت قند" to GlucoseColors.low
        value < 80 -> "پایین" to GlucoseColors.high
        value <= 150 -> "در محدوده" to GlucoseColors.inRange
        value <= 250 -> "بالا" to GlucoseColors.high
        else -> "خیلی بالا" to GlucoseColors.veryHigh
    }
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.clip(CircleShape).background(color)
                .padding(5.dp)
        )
        Text(labelFa, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
private fun SummaryRow(labelFa: String, valueFa: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            labelFa,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(valueFa, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NextStepCard(step: NextStepUi) {
    when (step) {
        is NextStepUi.DueNow -> ShortNextStepCard(
            titleFa = step.titleFa,
            summaryFa = step.summaryFa ?: step.detailFa,
            detailFa = step.detailFa.takeIf { step.summaryFa != null && it != step.summaryFa },
            tone = Tone.ACCENT,
            whyFa = step.whyFa,
        )
        is NextStepUi.MealStart -> {
            val title = if (step.meal == MealKind.SNACK) "وقت میان‌وعده است"
            else "وقت ${step.meal.labelFa} است"
            ShortNextStepCard(
                titleFa = title,
                summaryFa = step.summaryFa ?: step.detailFa,
                detailFa = step.detailFa.takeIf { step.summaryFa != null && it != step.summaryFa },
                tone = Tone.ACCENT,
                whyFa = step.whyFa,
            )
        }
        is NextStepUi.Future -> ShortNextStepCard(
            titleFa = "قدم بعدی",
            summaryFa = "${step.titleFa}، ساعت ${step.timeFa}" +
                if (step.tomorrow) " فردا" else "",
            detailFa = null,
            tone = Tone.GOOD,
            whyFa = step.whyFa,
        )
        NextStepUi.AllDone -> ShortNextStepCard(
            titleFa = "قدم بعدی",
            summaryFa = "همه‌چیز انجام شده. خیالت راحت.",
            detailFa = null,
            tone = Tone.GOOD,
        )
        NextStepUi.Loading -> ShortNextStepCard(
            titleFa = "قدم بعدی",
            summaryFa = "در حال آماده کردن…",
            detailFa = null,
            tone = Tone.ACCENT,
        )
    }
}

@Composable
private fun ShortNextStepCard(
    titleFa: String,
    summaryFa: String,
    detailFa: String?,
    tone: Tone,
    whyFa: String? = null,
) {
    var expanded by rememberSaveable(titleFa, summaryFa) { mutableStateOf(false) }
    var whyShown by rememberSaveable(titleFa, summaryFa, whyFa) {
        mutableStateOf(false)
    }
    val palette = tonePalette(tone, isDarkHome())
    val colors = CardDefaults.cardColors(
        containerColor = palette.container,
        contentColor = palette.content,
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = colors,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, palette.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            Modifier
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            palette.border.copy(alpha = 0.16f),
                            Color.Transparent,
                        )
                    )
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(titleFa, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth())
            Text(summaryFa, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth())
            /* test51: «چرا؟» — one plain sentence, only on tap. */
            if (!whyFa.isNullOrBlank()) {
                AnimatedVisibility(visible = whyShown, enter = fadeIn() + expandVertically()) {
                    Text(
                        whyFa,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("next_step_why_text"),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { whyShown = !whyShown }
                        .testTag("next_step_why_button"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (whyShown) "بستن" else "چرا؟",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (!detailFa.isNullOrBlank() && cardBodyFa(detailFa, summaryFa).isNotBlank()) {
                AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically()) {
                    Text(
                        cardBodyFa(detailFa, summaryFa),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (expanded) "بستن" else "بیشتر بخوان",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}


/* U54-07: one icon per task kind, derived from the task itself so
   ExtraTaskUi needs no new field: basal, night/bedtime glucose,
   two-hour check and generic rechecks read differently at a glance. */
private fun taskIconRes(task: ExtraTaskUi): Int = when {
    task.target == Destination.BASAL -> R.drawable.ic_basal
    task.titleFa.contains("شب") || task.titleFa.contains("خواب") ->
        R.drawable.ic_alarm
    task.titleFa.contains("دو ساعت") -> R.drawable.ic_clock
    task.target == Destination.GLUCOSE -> R.drawable.ic_droplet
    else -> R.drawable.ic_check_circle
}

/* test51: a safety due item (hypo/ketone recheck, night check)
 * beyond the main action. Full card, own button, never folded. */
@Composable
private fun SafetyTaskCard(
    task: ExtraTaskUi,
    onNavigate: (Destination) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("home_safety_task_card"),
        colors = CardDefaults.cardColors(
            containerColor = tonePalette(
                Tone.DANGER, isDarkHome()).container,
            contentColor = tonePalette(
                Tone.DANGER, isDarkHome()).content,
        ),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            2.dp, tonePalette(Tone.DANGER, isDarkHome()).border),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(taskIconRes(task)),
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(task.titleFa, style = MaterialTheme.typography.titleLarge)
            }
            if (task.whyFa.isNotBlank()) {
                Text(
                    task.whyFa,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            SecondaryButton(
                task.actionLabelFa,
                iconRes = taskIconRes(task),
                modifier = Modifier.fillMaxWidth(),
            ) { onNavigate(task.target) }
        }
    }
}

/* test51: routine due items folded behind one «کار دیگر» bar.
 * One tap opens them; each keeps its own button. Safety items
 * never reach this card (see SafetyTaskCard). */
@Composable
private fun FoldedTasksCard(
    tasks: List<ExtraTaskUi>,
    onNavigate: (Destination) -> Unit,
) {
    var open by rememberSaveable(tasks.map { it.titleFa }) {
        mutableStateOf(false)
    }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("home_folded_tasks_card"),
        colors = CardDefaults.cardColors(
            containerColor = tonePalette(
                Tone.ACCENT, isDarkHome()).container,
            contentColor = tonePalette(
                Tone.ACCENT, isDarkHome()).content,
        ),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            1.dp, tonePalette(Tone.ACCENT, isDarkHome()).border),
    ) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { open = !open }
                    .testTag("home_folded_tasks_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (tasks.size == 1) "۱ کار دیگر"
                    else "${ir.ckar.diabetesapp.ui.faNumber(tasks.size.toDouble())} کار دیگر",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (open) "بستن" else "ببین",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            AnimatedVisibility(
                visible = open,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tasks.forEach { task ->
                        Text(
                            task.titleFa,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (task.whyFa.isNotBlank()) {
                            Text(
                                task.whyFa,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        SecondaryButton(
                            task.actionLabelFa,
                            iconRes = taskIconRes(task),
                            modifier = Modifier.fillMaxWidth(),
                        ) { onNavigate(task.target) }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun HomePreview() {
    DiabetesTheme {
        HomeScreen(
            state = HomeUiState(
                dateFa = "نمونه — یکشنبه",
                nextStep = NextStepUi.MealStart(
                    MealKind.SNACK,
                    "اول خوراکی را انتخاب کن؛ برنامه می‌گوید قند تازه لازم است یا نه.",
                ),
                lastGlucoseFa = "۱۱۶", lastGlucoseTimeFa = "۱۲:۳۰",
            ),
            onNavigate = {}, onStartMeal = {},
        )
    }
}


@Composable
private fun isDarkHome(): Boolean =
    MaterialTheme.colorScheme.background.let {
        (0.299 * it.red + 0.587 * it.green + 0.114 * it.blue) < 0.5
    }
