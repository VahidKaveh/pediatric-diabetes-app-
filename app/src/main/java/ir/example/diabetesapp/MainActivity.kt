package ir.example.diabetesapp

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ir.example.diabetesapp.integration.AppEffect
import ir.example.diabetesapp.platform.AlarmScheduler
import ir.example.diabetesapp.platform.NextStepWidget
import ir.example.diabetesapp.platform.NotificationChannels
import ir.example.diabetesapp.platform.PlatformPermissions
import ir.example.diabetesapp.platform.PlatformWorkers
import ir.example.diabetesapp.platform.ReportExporter
import ir.example.diabetesapp.ui.AppViewModel
import ir.example.diabetesapp.ui.Destination
import ir.example.diabetesapp.ui.DiabetesApp
import ir.example.diabetesapp.ui.MealKind
import ir.example.diabetesapp.ui.theme.DiabetesTheme
import java.io.File

/**
 * Entry point. All state and flows live in AppViewModel/AppController
 * (Room + DataStore + Keystore + domain + sync queue); this Activity
 * only handles Android surfaces: permissions, deep links from
 * alarms/shortcuts/widget, share sheet and SAF file pickers.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()
    private var pendingSave: AppEffect.SaveTextFile? = null

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPermissions() }

    private val createDocument = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pending = pendingSave
        pendingSave = null
        val uri = result.data?.data
        if (pending != null && uri != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(pending.content.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    private val openDocument = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        val content = uri?.let {
            ReportExporter.readFromUri(this, it)?.toString(Charsets.UTF_8)
        }
        viewModel.controller.onBackupFilePicked(content)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationChannels.ensure(this)
        AlarmScheduler.rescheduleAll(this)
        PlatformWorkers.enqueuePeriodicChecks(this)
        PlatformWorkers.enqueueSync(this)
        viewModel.start(destinationFrom(intent))
        mealFrom(intent)?.let { viewModel.controller.startMeal(it) }
        refreshPermissions()
        setContent {
            val state by viewModel.state.collectAsState()
            LaunchedEffect(Unit) {
                viewModel.effects.collect { effect -> handleEffect(effect) }
            }
            DiabetesTheme {
                DiabetesApp(state, viewModel.callbacks(
                    callPhone = { number ->
                        runCatching {
                            startActivity(
                                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
                            )
                        }
                    },
                    requestNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermission.launch(
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                        }
                    },
                    openExactAlarmSettings = {
                        runCatching {
                            startActivity(
                                PlatformPermissions.exactAlarmSettingsIntent(this)
                            )
                        }
                    },
                    openBatterySettings = {
                        runCatching {
                            startActivity(
                                PlatformPermissions.batterySettingsIntent(this)
                            )
                        }
                    },
                    testAlarm = {
                        val exact = PlatformPermissions.scheduleTestAlarm(this)
                        viewModel.controller.setTestAlarmMessage(
                            if (exact) {
                                "آلارم آزمایشی برای یک دقیقه دیگر تنظیم شد؛ برنامه را ببند و منتظر صدا و لرزش بمان."
                            } else {
                                "آلارم آزمایشی تنظیم شد ولی دقیق نیست؛ اول آلارم دقیق را فعال کن."
                            }
                        )
                    },
                ))
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val meal = mealFrom(intent)
        if (meal != null) viewModel.controller.startMeal(meal)
        else viewModel.controller.navigate(destinationFrom(intent))
    }

    /** Widget «غذا» shortcut opens the snack flow directly. */
    private fun mealFrom(intent: Intent?): MealKind? {
        val name = intent?.getStringExtra(NextStepWidget.EXTRA_MEAL) ?: return null
        return runCatching { MealKind.valueOf(name) }.getOrNull()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
    }

    private fun destinationFrom(intent: Intent?): Destination {
        val name = intent?.getStringExtra(AlarmScheduler.EXTRA_DESTINATION)
            ?: return Destination.HOME
        return runCatching { Destination.valueOf(name) }
            .getOrDefault(Destination.HOME)
    }

    private fun refreshPermissions() {
        viewModel.controller.setPermissions(PlatformPermissions.status(this))
    }

    private fun handleEffect(effect: AppEffect) {
        when (effect) {
            is AppEffect.ShareTextFile -> {
                val file: File = if (effect.pdfLinesFa != null) {
                    ReportExporter.writePdf(
                        this, effect.fileName, effect.titleFa,
                        effect.pdfLinesFa,
                    )
                } else {
                    val dir = File(cacheDir, "reports").apply { mkdirs() }
                    File(dir, effect.fileName).apply {
                        writeText(effect.content, Charsets.UTF_8)
                    }
                }
                runCatching {
                    startActivity(
                        ReportExporter.shareIntent(
                            this, file, effect.mimeType, effect.titleFa,
                        )
                    )
                }
            }
            is AppEffect.SaveTextFile -> {
                pendingSave = effect
                runCatching {
                    createDocument.launch(
                        ReportExporter.createDocumentIntent(
                            effect.mimeType, effect.fileName,
                        )
                    )
                }
            }
            AppEffect.PickBackupFile -> {
                runCatching {
                    openDocument.launch(
                        ReportExporter.openDocumentIntent(
                            arrayOf("application/json", "text/plain"),
                        )
                    )
                }
            }
        }
    }
}
