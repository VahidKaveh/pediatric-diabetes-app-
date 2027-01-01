package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.theme.AccentChoice
import ir.ckar.diabetesapp.ui.theme.Appearance
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
import ir.ckar.diabetesapp.ui.theme.ThemeMode
import ir.ckar.diabetesapp.ui.theme.accentSwatch

/**
 * «رنگ و ظاهر برنامه» — no manager PIN (test50). One tap changes
 * the look immediately, so the mother sees the result on this very
 * screen before going back. Only this phone changes; doses, alarms
 * and warning colors never do.
 */
@Composable
fun AppearanceScreen(
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
    onBack: () -> Unit,
) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle(
            "رنگ و ظاهر برنامه",
            "هر کدام را بزنی، همان لحظه عوض می‌شود. فقط روی همین گوشی.",
        )

        Text("روشن یا تیره؟", style = MaterialTheme.typography.titleLarge)
        Column(
            Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        ThemeMode.entries.forEach { mode ->
            ChoiceRow(
                labelFa = mode.labelFa,
                hintFa = when (mode) {
                    ThemeMode.SYSTEM -> "با تنظیم گوشی عوض می‌شود"
                    ThemeMode.LIGHT -> "پس‌زمینه روشن"
                    ThemeMode.DARK -> "پس‌زمینه تیره، برای شب"
                },
                selected = appearance.mode == mode,
                testTag = "appearance_mode_${mode.wire}",
            ) { onAppearanceChange(appearance.copy(mode = mode)) }
        }
        }

        Text("رنگ برنامه", style = MaterialTheme.typography.titleLarge)
        Column(
            Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        AccentChoice.entries.forEach { accent ->
            ChoiceRow(
                labelFa = accent.labelFa,
                hintFa = null,
                selected = appearance.accent == accent,
                testTag = "appearance_accent_${accent.wire}",
                swatch = accent,
            ) { onAppearanceChange(appearance.copy(accent = accent)) }
        }
        }

        InfoCard(
            "رنگ کارت‌ها با تم عوض نمی‌شود: قرمز یعنی حیاتی یا هشدار، آبی یعنی اطلاع‌رسانی، بنفش یعنی نکته و سبز یعنی خوب یا انجام‌شده.",
            Tone.ACCENT, alwaysExpanded = true,
        )
    }
}

@Composable
private fun ChoiceRow(
    labelFa: String,
    hintFa: String?,
    selected: Boolean,
    testTag: String,
    swatch: AccentChoice? = null,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(testTag)
            .selectable(selected = selected, role = Role.RadioButton) {
                onClick()
            }
            /* U54-04: one merged node per choice — label, hint and
               selected state are announced together, never as
               separate duplicate stops for the screen reader. */
            .semantics(mergeDescendants = true) {
                contentDescription = if (hintFa != null) {
                    "$labelFa، $hintFa"
                } else labelFa
            },
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = if (selected) {
            androidx.compose.foundation.BorderStroke(
                2.dp, MaterialTheme.colorScheme.primary,
            )
        } else {
            androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
            )
        },
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (selected) 3.dp else 1.dp,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (swatch != null) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .background(accentSwatch(swatch))
                        .border(
                            2.dp,
                            MaterialTheme.colorScheme.surface,
                            CircleShape,
                        ),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(labelFa, style = MaterialTheme.typography.titleMedium)
                if (hintFa != null) {
                    Text(
                        hintFa,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_check_circle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun AppearancePreview() {
    DiabetesTheme {
        AppearanceScreen(Appearance(), {}, {})
    }
}
