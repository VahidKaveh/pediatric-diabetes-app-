package ir.example.diabetesapp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.example.diabetesapp.ui.normalizeDigits

/** Scrollable page: one decision, generous spacing, nothing clipped. */
@Composable
fun Page(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { content() }
}

enum class Tone { PLAIN, ACCENT, GOOD, WARN, DANGER }

@Composable
fun InfoCard(textFa: String, tone: Tone = Tone.PLAIN, titleFa: String? = null) {
    val colors = when (tone) {
        Tone.PLAIN -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        Tone.ACCENT -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        Tone.GOOD -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        Tone.WARN -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        Tone.DANGER -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (titleFa != null) Text(titleFa, style = MaterialTheme.typography.titleLarge)
            Text(textFa, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** The one primary action of a screen. Minimum 64dp tall. */
@Composable
fun BigButton(labelFa: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
    ) { Text(labelFa, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun SecondaryButton(labelFa: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
    ) { Text(labelFa, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

/** Big numeric entry. Accepts Persian/Arabic digits, reports ASCII digits. */
@Composable
fun BigNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    labelFa: String,
    helperFa: String? = null,
    errorFa: String? = null,
    decimal: Boolean = false,
    password: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val normalized = normalizeDigits(raw)
            val filtered = normalized.filter { it.isDigit() || (decimal && it == '.') }
            onValueChange(filtered)
        },
        label = { Text(labelFa, style = MaterialTheme.typography.bodyLarge) },
        supportingText = {
            when {
                errorFa != null -> Text(errorFa, color = MaterialTheme.colorScheme.error)
                helperFa != null -> Text(helperFa)
            }
        },
        isError = errorFa != null,
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                password -> KeyboardType.NumberPassword
                decimal -> KeyboardType.Decimal
                else -> KeyboardType.Number
            }
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .semantics { contentDescription = labelFa },
    )
}

@Composable
fun ScreenTitle(titleFa: String, subtitleFa: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titleFa, style = MaterialTheme.typography.headlineMedium)
        if (subtitleFa != null) {
            Text(subtitleFa, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
