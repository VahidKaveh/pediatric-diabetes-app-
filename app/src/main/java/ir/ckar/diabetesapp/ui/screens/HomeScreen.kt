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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.HomeUiState
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.NextStepUi
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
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
    onInstallUpdate: () -> Unit = {},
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
        if (state.dateFa.isNotBlank()) {
            Text(
                state.dateFa,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.updateAvailableFa?.let { updateFa ->
            InfoCard(updateFa, Tone.ACCENT,
                titleFa = "به‌روزرسانی برنامه", alwaysExpanded = true)
            BigButton("گرفتن و نصب نسخه تازه",
                iconRes = R.drawable.ic_check_circle) {
                onInstallUpdate()
            }
        }

        when {
            state.hypoInProgress -> InfoCard(
                "افت قند ناتمام است. اول همین را تمام کن.",
                Tone.DANGER, titleFa = "ادامه افت قند", alwaysExpanded = true,
            )
            state.pendingConfirmFa != null -> InfoCard(
                state.pendingConfirmFa, Tone.WARN, titleFa = "هنوز تزریق نشده",
                alwaysExpanded = true,
            )
            else -> NextStepCard(state.nextStep)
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
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "پیام از ${msg.senderLabelFa} • ${msg.timeFa}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        msg.bodyFa,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    SecondaryButton(
                        "دیدم",
                        iconRes = R.drawable.ic_check_circle,
                        modifier = Modifier.fillMaxWidth().testTag("family_msg_ack_button"),
                    ) { onAckFamilyMessage(msg.id) }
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
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                ),
            ) {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "تعارض ثبت‌ها",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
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
            InfoCard(it, Tone.WARN, titleFa = state.titrationTitleFa,
                summaryFa = state.titrationSummaryFa,
                alwaysExpanded = true)
            if (state.titrationNeedsManager) {
                SecondaryButton("بررسی و تأیید مدیر", iconRes = R.drawable.ic_settings) {
                    onNavigate(Destination.DOCTOR_ORDER)
                }
            }
        }
        state.alarmWarningFa?.let {
            InfoCard(it, Tone.WARN, titleFa = "آلارم‌ها", alwaysExpanded = true)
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
            InfoCard(it, Tone.WARN, titleFa = "توجه قند",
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
                            "آخرین قند",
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

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                "ثبت قند", iconRes = R.drawable.ic_droplet,
                modifier = Modifier.weight(1f),
            ) { onNavigate(Destination.GLUCOSE) }
            SecondaryButton(
                "غذا و میان‌وعده", iconRes = R.drawable.ic_snack,
                modifier = Modifier.weight(1f),
            ) { onStartMeal(null) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                "نشانه افت دارد", iconRes = R.drawable.ic_warning,
                modifier = Modifier.weight(1f),
            ) { onNavigate(Destination.HYPO) }
            SecondaryButton(
                "به‌زودی می‌خوابد", iconRes = R.drawable.ic_clock,
                modifier = Modifier.weight(1f),
            ) { onBedtimeSoon() }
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
        )
        is NextStepUi.MealStart -> {
            val title = if (step.meal == MealKind.SNACK) "وقت میان‌وعده است"
            else "وقت ${step.meal.labelFa} است"
            ShortNextStepCard(
                titleFa = title,
                summaryFa = step.summaryFa ?: step.detailFa,
                detailFa = step.detailFa.takeIf { step.summaryFa != null && it != step.summaryFa },
                tone = Tone.ACCENT,
            )
        }
        is NextStepUi.Future -> InfoCard(
            "${step.titleFa}، ساعت ${step.timeFa}${if (step.tomorrow) " فردا" else ""}.",
            Tone.GOOD, titleFa = "قدم بعدی",
        )
        NextStepUi.AllDone -> InfoCard(
            "همه‌چیز انجام شده. خیالت راحت.", Tone.GOOD, titleFa = "قدم بعدی",
        )
        NextStepUi.Loading -> InfoCard(
            "در حال آماده کردن…", Tone.PLAIN, titleFa = "قدم بعدی",
        )
    }
}

@Composable
private fun ShortNextStepCard(
    titleFa: String,
    summaryFa: String,
    detailFa: String?,
    tone: Tone,
) {
    var expanded by rememberSaveable(titleFa, summaryFa) { mutableStateOf(false) }
    val colors = when (tone) {
        Tone.GOOD -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        else -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = colors,
        shape = RoundedCornerShape(28.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            Modifier
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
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
            if (!detailFa.isNullOrBlank()) {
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
