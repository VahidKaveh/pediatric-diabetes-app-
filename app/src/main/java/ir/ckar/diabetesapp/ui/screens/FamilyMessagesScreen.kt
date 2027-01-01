package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.domain.FAMILY_MESSAGE_PAGE_SIZE
import ir.ckar.diabetesapp.domain.familyMessageVisibleBatches
import ir.ckar.diabetesapp.ui.FamilyMessagesUiState
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone

private val DEVICE_ROLE_OPTIONS = listOf(
    "mother" to "مادر",
    "father" to "پدر",
    "child" to "کودک",
)

private val TARGET_ROLE_OPTIONS = listOf(
    "mother" to "مادر",
    "father" to "پدر",
    "child" to "کودک",
    "all" to "همه",
)

/**
 * test41: open to the whole family (no manager PIN) — assign this
 * phone's role, send a short targeted message to a specific family
 * phone (e.g. Mother: «قند را چک کن.») and inspect read receipts.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FamilyMessagesScreen(
    state: FamilyMessagesUiState,
    saving: Boolean,
    onSetDeviceRole: (String) -> Unit,
    onSendMessage: (targetRoleWire: String, bodyFa: String, replyToId: String?) -> Unit,
    onBack: () -> Unit,
) {
    var targetRole by remember(state.targetRoleWire) { mutableStateOf(state.targetRoleWire) }
    var draft by remember(state.draftFa) { mutableStateOf(state.draftFa) }
    var replyToId by remember(state.replyToId) { mutableStateOf(state.replyToId) }
    var replyBody by remember(state.replyToBodyFa) { mutableStateOf(state.replyToBodyFa) }
    var replySender by remember(state.replyToSenderLabelFa) {
        mutableStateOf(state.replyToSenderLabelFa)
    }
    /* test63: last 5 messages first; «نمایش بیشتر» adds 5 older. */
    var visibleCount by remember {
        mutableStateOf(FAMILY_MESSAGE_PAGE_SIZE)
    }
    if (targetRole !in state.activeTargetWires) {
        targetRole = state.activeTargetWires.firstOrNull() ?: targetRole
    }

    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    if (saving) "در حال ارسال…" else "ارسال پیام",
                    enabled = !saving && draft.isNotBlank() &&
                        targetRole in state.activeTargetWires,
                    loading = saving,
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f).testTag("family_msg_send_button"),
                ) {
                    /* test48: keep the draft until the controller
                       confirms send/queue (it clears draftFa then);
                       a refused send must not eat the text. */
                    onSendMessage(targetRole, draft.trim(), replyToId)
                }
                SecondaryButton(
                    "برگرد",
                    iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        if (state.deviceRoleWire == "mother" && state.roleExplicit) {
            ScreenTitle("پیام‌ها", "پیام را بنویس و بفرست. زیر هر پیام می‌نویسد رسیده یا دیده شده.")
        } else {
            ScreenTitle("پیام خانواده", "پیام کوتاه فقط به گوشی انتخاب‌شده می‌رسد. همه ساعت‌ها تهران است.")
        }
        /* test63: compose box at the very top — no scrolling
           past the whole history to write a message. */
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("گیرنده پیام", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TARGET_ROLE_OPTIONS.forEach { (wire, label) ->
                        val active = wire in state.activeTargetWires
                        FilterChip(
                            selected = targetRole == wire,
                            enabled = active,
                            onClick = { targetRole = wire },
                            label = {
                                Text(if (active) label else "$label (فعال نیست)")
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                                .testTag("target_role_$wire"),
                        )
                    }
                }
                if (state.presenceKnown && state.activeTargetWires.isEmpty()) {
                    Text(
                        "گیرنده فعال دیگری نیست؛ اول گوشی خانواده باید وصل و نقشش ثابت شود.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (replyToId != null) {
                    Text(
                        "پاسخ به ${replySender ?: "خانواده"}: «${replyBody ?: ""}»",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    SecondaryButton("پاسخ را لغو کن", modifier = Modifier.fillMaxWidth()) {
                        replyToId = null; replyBody = null; replySender = null
                    }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 140) draft = it },
                    label = { Text("متن پیام کوتاه (مثلاً: قند را چک کن.)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("family_msg_input"),
                )
            }
        }

        state.errorFa?.let { InfoCard(it, Tone.DANGER, alwaysExpanded = true) }
        if (!state.notificationsGranted) {
            InfoCard(
                "اجازه اعلان این گوشی خاموش است؛ پیام خانواده صدا و اعلان نمی‌دهد. از تنظیمات گوشی، اعلان برنامه را روشن کن.",
                Tone.DANGER, alwaysExpanded = true,
            )
        }
        if (!state.roleExplicit) {
            InfoCard(
                "نقش این گوشی هنوز انتخاب نشده؛ پایین نقش درست را بزن تا پیام‌ها به همین گوشی برسند.",
                Tone.WARN, alwaysExpanded = true,
            )
        }
        state.savedFa?.let { InfoCard(it, Tone.GOOD, alwaysExpanded = true) }

        if (!(state.deviceRoleWire == "mother" && state.roleExplicit)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("نقش این گوشی", style = MaterialTheme.typography.titleMedium)
                if (state.roleExplicit) {
                    val ownLabel = DEVICE_ROLE_OPTIONS
                        .firstOrNull { it.first == state.deviceRoleWire }?.second
                        ?: state.deviceRoleWire
                    Text(
                        "نقش این گوشی: $ownLabel — ثابت است و از اینجا عوض نمی‌شود.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    Text(
                        "نقش این گوشی را یک بار انتخاب کن؛ بعد از انتخاب ثابت می‌ماند.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DEVICE_ROLE_OPTIONS.forEach { (wire, label) ->
                            FilterChip(
                                selected = state.deviceRoleWire == wire,
                                onClick = { onSetDeviceRole(wire) },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .testTag("device_role_$wire"),
                            )
                        }
                    }
                }
            }
        }

        }
        if (state.messages.isEmpty()) {
            InfoCard("هنوز پیامی نیست؛ پیام بفرستی اینجا مثل چت دیده می‌شود و وضعیت رسیده یا دیده‌شده‌اش هم زیرش می‌آید.", Tone.PLAIN, alwaysExpanded = true)
        }
        if (state.messages.isNotEmpty()) {
            Text("پیام‌ها — پنج پیام تازه بالا", style = MaterialTheme.typography.titleMedium)
            /* test63: newest batch of 5 on top, older batches
               below; chronological inside each batch. Delivery /
               seen status lines stay on every message card. */
            familyMessageVisibleBatches(
                state.messages, visibleCount,
            ).forEachIndexed { batchIndex, batch ->
                Text(
                    if (batchIndex == 0) "تازه‌ترین پیام‌ها"
                    else "پیام‌های قبلی",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                batch.forEach { msg ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.isOwn)
                        Arrangement.Start else Arrangement.End,
                ) {
                Card(
                    modifier = Modifier.fillMaxWidth(0.88f).testTag("family_msg_row_${msg.id}"),
                    colors = CardDefaults.cardColors(containerColor = if (msg.isOwn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            if (msg.isOwn) "من فرستادم" else "از ${msg.senderLabelFa}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        msg.replyToBodyFa?.let {
                            Text(
                                "در پاسخ به: «$it»",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(msg.bodyFa, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "برای: ${msg.targetLabelFa} • ${msg.timeFa} تهران",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            msg.statusFa,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (msg.isOwn) {
                            Text(
                                msg.receiptFa,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (msg.seen) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (msg.canReply && msg.senderRoleWire != null) {
                            SecondaryButton(
                                "پاسخ بده",
                                modifier = Modifier.fillMaxWidth()
                                    .testTag("family_msg_reply_${msg.id}"),
                            ) {
                                targetRole = msg.senderRoleWire
                                replyToId = msg.id
                                replyBody = msg.bodyFa
                                replySender = msg.senderLabelFa
                            }
                        }
                    }
                }
                }
                }
            }
            if (visibleCount < state.messages.size) {
                SecondaryButton(
                    "نمایش بیشتر",
                    modifier = Modifier.fillMaxWidth()
                        .testTag("family_msg_show_more"),
                ) { visibleCount += FAMILY_MESSAGE_PAGE_SIZE }
            }
        }

    }
}
