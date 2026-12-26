package com.odakkilit.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay

sealed interface Screen {
    data object Home : Screen
    data object Setup : Screen
    data object AppList : Screen
    data object Support : Screen
    data class Edit(val schedule: Schedule?) : Screen
}

data class Granted(val usage: Boolean, val overlay: Boolean, val battery: Boolean, val notifications: Boolean) {
    val canLock get() = usage && overlay
    val all get() = canLock && battery && notifications
}

data class UiState(val allowed: Set<String>, val schedules: List<Schedule>, val status: LockStatus)

private val colors = darkColorScheme(
    primary = Color(0xFF5ED6B4), onPrimary = Color(0xFF08261F),
    primaryContainer = Color(0xFF17443A), onPrimaryContainer = Color(0xFFC5F3E5),
    secondaryContainer = Color(0xFF17443A), onSecondaryContainer = Color(0xFFC5F3E5),
    tertiaryContainer = Color(0xFF17443A), onTertiaryContainer = Color(0xFFC5F3E5),
    background = Color(0xFF0E1B26), onBackground = Color(0xFFEAF1F5),
    surface = Color(0xFF0E1B26), onSurface = Color(0xFFEAF1F5), onSurfaceVariant = Color(0xFFA8B8C4),
    surfaceContainerLowest = Color(0xFF0B161F), surfaceContainerLow = Color(0xFF152634),
    surfaceContainer = Color(0xFF182B3A), surfaceContainerHigh = Color(0xFF1C3242), surfaceContainerHighest = Color(0xFF243D4F),
    surfaceVariant = Color(0xFF243D4F), outline = Color(0xFF6E8494), outlineVariant = Color(0xFF2D4759),
)

class MainActivity : ComponentActivity() {
    val store by lazy { Store.get(this) }
    val donation by lazy { Donation(this) }

    var screen by mutableStateOf<Screen>(Screen.Home)
    var granted by mutableStateOf(Granted(false, false, false, false))
    var state by mutableStateOf(UiState(emptySet(), emptyList(), LockStatus(null, null)))
    var now by mutableLongStateOf(System.currentTimeMillis())

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        refresh()
        if (!ok && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) openNotificationSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        store.firstUse
        refresh()
        if (!granted.canLock) screen = Screen.Setup
        handle(intent)
        setContent {
            MaterialTheme(colors) {
                Surface {
                    LaunchedEffect(Unit) {
                        while (true) {
                            now = System.currentTimeMillis()
                            val s = store.status(now)
                            if (s != state.status) refresh()
                            delay(1000)
                        }
                    }
                    BackHandler(screen != Screen.Home) { screen = Screen.Home }
                    when (val s = screen) {
                        Screen.Home -> HomeScreen(this)
                        Screen.Setup -> SetupScreen(this)
                        Screen.AppList -> AppListScreen(this)
                        Screen.Support -> SupportScreen(this)
                        is Screen.Edit -> EditScreen(this, s.schedule)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        LockController.tick(applicationContext)
    }

    override fun onDestroy() {
        donation.close()
        super.onDestroy()
    }

    /** Bağış bildiriminden gelindiyse ilgili tutarı açar. */
    private fun handle(intent: Intent) {
        val id = intent.getStringExtra("donate") ?: return
        intent.removeExtra("donate")
        getSystemService(NotificationManager::class.java).cancel(LockController.DONATION_NOTIFICATION)
        screen = Screen.Support
        if (Donation.PRODUCTS.any { it.id == id }) donation.give(id)
    }

    fun refresh() {
        granted = Granted(Permissions.usage(this), Permissions.overlay(this), Permissions.battery(this), Permissions.notifications(this))
        state = UiState(store.allowed, store.schedules, store.status())
    }

    /** Sonucu bildirir; başarılıysa alarmları ve servisi günceller. */
    fun apply(result: Store.Result): Boolean {
        when (result) {
            Store.Result.LOCKED -> toast("Kilit sürerken ayarlar değiştirilemez.")
            Store.Result.LIMIT -> toast("Telefon her 24 saatte en az 1 saat açık kalmalı. Diğer planlarla toplam süreyi azaltın.")
            Store.Result.OK -> LockController.tick(applicationContext)
        }
        refresh()
        return result == Store.Result.OK
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun open(vararg intents: Intent) {
        for (i in intents) if (runCatching { startActivity(i) }.isSuccess) return
        toast("Bu ayar telefonunuzda açılamadı. Ayarlar uygulamasından OdakKilit'i bulun.")
    }

    private val self get() = Uri.parse("package:$packageName")

    fun askUsage() = open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, self), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    fun askOverlay() = open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))

    @SuppressLint("BatteryLife")
    fun askBattery() = open(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, self), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    )

    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else openNotificationSettings()
    }

    private fun openNotificationSettings() =
        open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
}
