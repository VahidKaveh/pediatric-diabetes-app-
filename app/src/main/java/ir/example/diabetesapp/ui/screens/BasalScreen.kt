package ir.example.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.example.diabetesapp.R
import ir.example.diabetesapp.ui.components.BigButton
import ir.example.diabetesapp.ui.components.InfoCard
import ir.example.diabetesapp.ui.components.Page
import ir.example.diabetesapp.ui.components.ScreenTitle
import ir.example.diabetesapp.ui.components.SecondaryButton
import ir.example.diabetesapp.ui.components.Tone

/** Basal insulin confirmation: amount/time come from doctor settings. */
@Composable
fun BasalScreen(
    detailFa: String,
    saving: Boolean,
    onRecord: (done: Boolean) -> Unit,
    onBack: () -> Unit,
    basalSet: Boolean = true,
) {
    Page(
        bottomBar = {
            if (basalSet) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BigButton(
                        "زدم، ثبت کن", enabled = !saving,
                        iconRes = R.drawable.ic_check_circle,
                        modifier = Modifier.weight(1.4f),
                    ) { onRecord(true) }
                    SecondaryButton(
                        "نزدم / جا افتاد", enabled = !saving,
                        modifier = Modifier.weight(1f),
                    ) { onRecord(false) }
                }
            }
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("انسولین پایه")
        if (detailFa.isNotBlank()) {
            InfoCard(detailFa, Tone.ACCENT, titleFa = "دستور پزشک")
        }
    }
}
