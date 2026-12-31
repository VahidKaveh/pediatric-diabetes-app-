package ir.ckar.diabetesapp

import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ir.ckar.diabetesapp.integration.AppEffect
import ir.ckar.diabetesapp.platform.AlarmScheduler
import ir.ckar.diabetesapp.platform.NextStepWidget
import ir.ckar.diabetesapp.platform.NotificationChannels
import ir.ckar.diabetesapp.platform.PlatformPermissions
import ir.ckar.diabetesapp.platform.PlatformWorkers
import ir.ckar.diabetesapp.platform.ReportExporter
import ir.ckar.diabetesapp.ui.AppViewModel
import ir.ckar.diabetesapp.ui.Destination
import ir.ckar.diabetesapp.ui.DiabetesApp
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.data.AppearanceStore
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme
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
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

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
            val ok = runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(pending.content.toByteArray(Charsets.UTF_8))
                } ?: error("no stream")
            }.isSuccess
            viewModel.controller.showNotice(
                if (ok) "فایل ذخیره شد." else "ذخیره فایل انجام نشد؛ دوباره تلاش کن.")
        } else if (pending != null) {
            viewModel.controller.showNotice("ذخیره لغو شد؛ فایلی ساخته نشد.")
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
        enableEdgeToEdge()
        NotificationChannels.ensure(this)
        AlarmScheduler.rescheduleAll(this)
        PlatformWorkers.enqueuePeriodicChecks(this)
        PlatformWorkers.enqueueSync(this)
        viewModel.start(destinationFrom(intent))
        updateVersionFrom(intent)?.let { code ->
            lifecycleScope.launch {
                viewModel.controller.ensureLoaded()
                viewModel.controller.onUpdateNoticeSeen(code)
            }
        }
        mealFrom(intent)?.let { viewModel.controller.startMeal(it) }
        refreshPermissions()
        registerNetworkCallback()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(15_000L)
                    viewModel.controller.refreshFromServerQuietly()
                }
            }
        }
        setContent {
            val state by viewModel.state.collectAsState()
            LaunchedEffect(Unit) {
                viewModel.effects.collect { effect -> handleEffect(effect) }
            }
            var appearance by remember {
                mutableStateOf(AppearanceStore.load(this@MainActivity))
            }
            DiabetesTheme(appearance) {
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
                    openFullScreenSettings = {
                        val ok = runCatching {
                            startActivity(
                                PlatformPermissions.fullScreenSettingsIntent(this)
                            )
                        }.isSuccess
                        if (!ok) viewModel.controller.showNotice(
                            "صفحه آلارم تمام‌صفحه باز نشد. برو تنظیمات گوشی ← برنامه‌ها ← برنامه دیابت ← اعلان‌ها و روشنش کن.")
                    },
                    openDndSettings = {
                        val ok = runCatching {
                            startActivity(
                                PlatformPermissions.dndAccessSettingsIntent()
                            )
                        }.isSuccess
                        if (!ok) viewModel.controller.showNotice(
                            "صفحه اجازه «مزاحم نشوید» باز نشد. برو تنظیمات گوشی ← اعلان‌ها ← مزاحم نشوید و برنامه دیابت را روشن کن.")
                    },
                    testAlarm = {
                        val exact = PlatformPermissions.scheduleTestAlarm(this)
                        viewModel.controller.setTestAlarmMessage(
                            if (exact) {
                                "آلارم آزمایشی برای یک دقیقه دیگر تنظیم شد؛ برنامه را ببند و منتظر صدا و لرزش بمان."
                            } else {
                                "آلارم آزمایشی تنظیم شد ولی دقیق نیست. اول آلارم دقیق را روشن کن."
                            }
                        )
                    },
                ), appearance = appearance, onAppearanceChange = { next ->
                    appearance = next
                    AppearanceStore.save(this@MainActivity, next)
                })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateVersionFrom(intent)?.let { code ->
            lifecycleScope.launch {
                viewModel.controller.ensureLoaded()
                viewModel.controller.onUpdateNoticeSeen(code)
            }
        }
        val meal = mealFrom(intent)
        if (meal != null) viewModel.controller.startMeal(meal)
        else viewModel.controller.navigateExternal(destinationFrom(intent))
    }

    /** Widget «غذا» shortcut opens the snack flow directly. */
    private fun mealFrom(intent: Intent?): MealKind? {
        val name = intent?.getStringExtra(NextStepWidget.EXTRA_MEAL) ?: return null
        return runCatching { MealKind.valueOf(name) }.getOrNull()
    }

    override fun onPause() {
        viewModel.controller.onAppPaused()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        viewModel.controller.onAppResumed()
        refreshPermissions()
        updateCurrentNetworkState()
        viewModel.controller.refreshFromServerQuietly()
    }

    override fun onDestroy() {
        networkCallback?.let { cb ->
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        super.onDestroy()
    }

    private var lastNetworkOnline: Boolean? = null
    private var lastNetworkValidated: Boolean = false

    private fun updateCurrentNetworkState() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val online = runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
        lastNetworkOnline = online
        viewModel.controller.setNetworkOnline(online)
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        updateCurrentNetworkState()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread {
                    val caps = cm.getNetworkCapabilities(network)
                    val validated = caps != null &&
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    if (validated && lastNetworkOnline != true) {
                        lastNetworkOnline = true
                        viewModel.controller.onNetworkRestored()
                    }
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                runOnUiThread {
                    val validated =
                        networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    val wasOnline = lastNetworkOnline
                    lastNetworkOnline = validated
                    val nowValidated = networkCapabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    /* test48: one restore signal per transition. */
                    val restored = (nowValidated &&
                        !lastNetworkValidated) ||
                        (validated && wasOnline != true)
                    lastNetworkValidated = nowValidated
                    if (restored) {
                        viewModel.controller.onNetworkRestored()
                    } else if (!validated && wasOnline == true) {
                        viewModel.controller.setNetworkOnline(false)
                    }
                }
            }

            override fun onLost(network: Network) {
                runOnUiThread { updateCurrentNetworkState() }
            }
        }
        val registered = runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess
        if (registered) networkCallback = cb
    }

    private fun updateVersionFrom(intent: Intent?): Long? =
        intent?.getLongExtra(
            ir.ckar.diabetesapp.platform.AlarmNotifications
                .EXTRA_UPDATE_VERSION, 0,
        )?.takeIf { it > 0 }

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
                val file: File = if (effect.pdfDoctorRows != null) {
                    ReportExporter.writeDoctorPdf(
                        this, effect.fileName, effect.titleFa,
                        effect.pdfDoctorRows, effect.pdfFoodRows,
                        effect.pdfStatsLinesFa,
                    )
                } else {
                    ReportExporter.writeTextFile(
                        this, effect.fileName, effect.content)
                }
                val shared = runCatching {
                    startActivity(
                        ReportExporter.shareIntent(
                            this, file, effect.mimeType, effect.titleFa,
                        )
                    )
                }.isSuccess
                if (!shared) viewModel.controller.showNotice(
                    "اشتراک‌گذاری باز نشد؛ دوباره تلاش کن.")
            }
            is AppEffect.SaveTextFile -> {
                pendingSave = effect
                val ok = runCatching {
                    createDocument.launch(
                        ReportExporter.createDocumentIntent(
                            effect.mimeType, effect.fileName,
                        )
                    )
                }.isSuccess
                if (!ok) viewModel.controller.showNotice(
                    "انتخاب محل ذخیره باز نشد؛ دوباره تلاش کن.")
            }
            AppEffect.PickBackupFile -> {
                val ok = runCatching {
                    openDocument.launch(
                        ReportExporter.openDocumentIntent(
                            arrayOf("application/json", "text/plain"),
                        )
                    )
                }.isSuccess
                if (!ok) viewModel.controller.showNotice(
                    "انتخاب فایل پشتیبان باز نشد؛ دوباره تلاش کن.")
            }
        }
    }
}
