package ir.example.diabetesapp.ui.screens

import androidx.compose.runtime.Composable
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
    Page {
        ScreenTitle("انسولین پایه")
        if (detailFa.isNotBlank()) InfoCard(detailFa, Tone.ACCENT)
        if (basalSet) {
            BigButton("زدم، ثبت کن", enabled = !saving) { onRecord(true) }
            SecondaryButton("نزدم / جا افتاد", enabled = !saving) { onRecord(false) }
        }
        SecondaryButton("برگرد") { onBack() }
    }
}
