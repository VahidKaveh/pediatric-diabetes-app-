package ir.ckar.diabetesapp.platform

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.data.AppearanceStore
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/**
 * Widget personalization, opened when the widget is placed and again
 * by long-pressing it (reconfigurable). Simple and persistent per
 * widget instance: show/hide the last glucose (hidden by default)
 * and choose the third shortcut. Nothing sensitive is required.
 */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(Activity.RESULT_CANCELED)
        val widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val initial = NextStepWidget.configOf(this, widgetId)
        setContent {
            DiabetesTheme(AppearanceStore.load(this)) {
                Surface(color = MaterialTheme.colorScheme.background) {
                WidgetConfigContent(
                    initial = initial,
                    onSave = { config ->
                        NextStepWidget.saveConfig(this, widgetId, config)
                        setResult(
                            Activity.RESULT_OK,
                            Intent().putExtra(
                                AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId,
                            ),
                        )
                        finish()
                    },
                )
                }
            }
        }
    }
}

@Composable
fun WidgetConfigContent(
    initial: WidgetConfig,
    onSave: (WidgetConfig) -> Unit,
) {
    var showGlucose by remember { mutableStateOf(initial.showLastGlucose) }
    var shortcut by remember { mutableStateOf(initial.shortcut) }
    Page(
        consumeNavigationBarInsets = true,
        bottomBar = {
            BigButton("همین خوب است، ذخیره کن") {
                onSave(WidgetConfig(showGlucose, shortcut))
            }
        },
    ) {
        ScreenTitle(
            "ویجت صفحه اصلی",
            "قدم بعدی و ثبت سریع قند و غذا همیشه روی ویجت هست.",
        )
        InfoCard(
            "آخرین قند پیش‌فرض روی ویجت نشان داده نمی‌شود تا هر کس گوشی را " +
                "برداشت عدد را نبیند. اگر می‌خواهی خودت سریع ببینی، روشنش کن. " +
                "ویجت روی صفحه قفل گوشی نمی‌آید.",
            Tone.PLAIN,
            titleFa = "حریم خصوصی",
            summaryFa = "آخرین قند به‌طور پیش‌فرض پنهان است و ویجت روی صفحه قفل نمی‌آید.",
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "نمایش آخرین قند روی ویجت",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Switch(checked = showGlucose, onCheckedChange = { showGlucose = it })
        }
        Text(
            "دکمه سوم ویجت چه باشد؟",
            style = MaterialTheme.typography.titleMedium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WidgetShortcut.entries.forEach { option ->
                FilterChip(
                    selected = shortcut == option,
                    onClick = { shortcut = option },
                    label = {
                        Text(option.labelFa, style = MaterialTheme.typography.labelLarge)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                )
            }
        }
        Text(
            "بعداً هم با نگه‌داشتن انگشت روی ویجت می‌توانی همین‌ها را عوض کنی.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
