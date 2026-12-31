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
    onSendMessage: (targetRoleWire: String, bodyFa: String) -> Unit,
    onBack: () -> Unit,
) {
    var targetRole by remember(state.targetRoleWire) { mutableStateOf(state.targetRoleWire) }
    var draft by remember(state.draftFa) { mutableStateOf(state.draftFa) }

    Page(
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    if (saving) "در حال ارسال…" else "ارسال پیام",
                    enabled = !saving && draft.isNotBlank(),
                    loading = saving,
                    iconRes = R.drawable.ic_check_circle,
                    modifier = Modifier.weight(1.6f).testTag("family_msg_send_button"),
                ) {
                    /* test48: keep the draft until the controller
                       confirms send/queue (it clears draftFa then);
                       a refused send must not eat the text. */
                    onSendMessage(targetRole, draft.trim())
                }
                SecondaryButton(
                    "برگرد",
                    iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle("پیام خانواده", "پیام کوتاه فقط به گوشی انتخاب‌شده می‌رسد.")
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

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("نقش این گوشی", style = MaterialTheme.typography.titleMedium)
                Text(
                    "اول نقش این گوشی را انتخاب کن تا پیام‌ها درست برسند و دیده‌شدن‌شان درست ثبت شود.",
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
                        FilterChip(
                            selected = targetRole == wire,
                            onClick = { targetRole = wire },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                                .testTag("target_role_$wire"),
                        )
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

        if (state.messages.isNotEmpty()) {
            Text("پیام‌های ارسال‌شده", style = MaterialTheme.typography.titleMedium)
            state.messages.forEach { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("family_msg_row_${msg.id}"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(msg.bodyFa, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "برای: ${msg.targetLabelFa} • ${msg.timeFa}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            msg.receiptFa,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (msg.seen) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
