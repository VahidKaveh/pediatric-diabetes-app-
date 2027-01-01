package ir.ckar.diabetesapp.ui.screens

import androidx.compose.runtime.Composable
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.TitrationChangeUiState
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone

/**
 * test57: plain explanation of a doctor-rule change, written for
 * an ordinary family: one clear message per card, simple words,
 * no technical terms, and exactly one action (back). Tapping the
 * change notification lands here. Each card answers, in order:
 * what changed (from X to Y), why, the exact readings with
 * dates, and since when it counts.
 */
@Composable
fun TitrationChangeScreen(
    state: TitrationChangeUiState,
    onBack: () -> Unit,
) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) {
                onBack()
            }
        },
    ) {
        ScreenTitle(
            "توضیح تغییر انسولین",
            "برنامه طبق دستور پزشک مقدار را عوض کرده و خبر داده؛ " +
                "دلیلش این‌جاست.",
        )
        if (state.items.isEmpty()) {
            InfoCard(state.emptyFa, Tone.ACCENT, alwaysExpanded = true)
        }
        state.items.forEach { item ->
            InfoCard(
                buildString {
                    append("${item.fromToFa}.\n")
                    append("از کی؟ ${item.sinceFa}\n")
                    append("${item.statusFa}\n")
                    if (item.reasonFa.isNotBlank()) {
                        append("\nچرا؟ ${item.reasonFa}\n")
                    }
                    if (item.evidenceLinesFa.isNotEmpty()) {
                        append("\nقندهایی که باعث این تغییر شدند:\n")
                        item.evidenceLinesFa.forEach { line ->
                            append("• $line\n")
                        }
                    }
                    if (item.ruleFa.isNotBlank()) {
                        append("\n${item.ruleFa}")
                    }
                }.trim(),
                Tone.ACCENT,
                titleFa = item.titleFa,
                summaryFa = item.insulinFa,
                alwaysExpanded = true,
            )
        }
    }
}
