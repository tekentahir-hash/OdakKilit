package com.odakkilit.app

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

/** Yalnızca kilit sürerken çalışır: izinli olmayan uygulamayı kapatıp kilit ekranını gösterir. */
class LockService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var overlay: LockOverlay
    private var helpers: Set<String> = Apps.helpers
    private var tracker = ForegroundTracker { helpers }
    private var lastEvent = 0L
    private var seenAtLast = 0
    private var allowed: Set<String> = emptySet()
    private var home: String? = null
    private var guarded: Set<String> = emptySet()
    private var until = 0L
    private var lastKick = 0L
    private var packagesAt = 0L
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LockController.channels(this)
        overlay = LockOverlay(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val lockedUntil = Store.get(this).status().lockedUntil
        val n = notification(lockedUntil ?: System.currentTimeMillis())
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        if (lockedUntil == null) {
            finish()
            return START_NOT_STICKY
        }
        until = lockedUntil
        refreshPackages()
        if (!running) {
            running = true
            handler.post(loop)
        }
        return START_STICKY
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.currentTimeMillis()
            // Bitişte ve saat değişikliğinde plan yeniden hesaplanır.
            if (now >= until || until - now > LockMath.MAX_LOCK) {
                val next = Store.get(this@LockService).status(now).lockedUntil
                if (next == null) return finish()
                until = next
            }
            val interactive = getSystemService(PowerManager::class.java).isInteractive
            try {
                enforce(now)
            } catch (e: Exception) {
                Log.e("OdakKilit", "Denetim hatası", e)
            }
            handler.postDelayed(this, if (interactive) 150 else 1500)
        }
    }

    private fun enforce(now: Long) {
        if (SystemClock.elapsedRealtime() - packagesAt > 60_000) refreshPackages()
        readEvents(now)
        // Telefon çalarken hiçbir şey çağrının önüne geçmez.
        if (ringing()) return overlay.hide()
        val front = tracker.current()
        val blocked = tracker.blocked(allowed, packageName)
        if (front.none { it in guarded }) GuardService.instance?.clear()
        if (front.isNotEmpty() && blocked.isEmpty()) return overlay.hide()
        // Ayarlar gibi bazı ekranlar üstteki pencereleri gizleyebildiği için uygulama ayrıca arka plana atılır.
        if (blocked.any { it != home } && SystemClock.elapsedRealtime() - lastKick > if (blocked.any { it in guarded }) 300 else 700) {
            lastKick = SystemClock.elapsedRealtime()
            if (GuardService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) != true)
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        overlay.show(until)
    }

    /** Telefon araması veya WhatsApp gibi bir uygulamadan gelen arama çalıyor mu. */
    private fun ringing(): Boolean {
        val audio = getSystemService(AudioManager::class.java)
        return audio.mode == AudioManager.MODE_RINGTONE ||
            audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE }
    }

    private fun refreshPackages() {
        packagesAt = SystemClock.elapsedRealtime()
        val chosen = Store.get(this).allowed
        allowed = Apps.effectiveAllowed(this, chosen)
        helpers = Apps.helpers - chosen
        home = Apps.defaultHome(this)
        guarded = Apps.guarded(this)
    }

    @Suppress("DEPRECATION")
    private fun readEvents(now: Long) {
        if (lastEvent == 0L || now < lastEvent) {
            tracker = ForegroundTracker { helpers }
            lastEvent = now - LockMath.DAY
            seenAtLast = 0
        }
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(lastEvent, now + 1000) ?: return
        val e = UsageEvents.Event()
        // Son okunan milisaniyedeki olaylar tekrar gelir; daha önce sayılanlar atlanır.
        val from = lastEvent
        var skip = seenAtLast
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.timeStamp == from && skip > 0) { skip--; continue }
            if (e.timeStamp == lastEvent) seenAtLast++
            else if (e.timeStamp > lastEvent) { lastEvent = e.timeStamp; seenAtLast = 1 }
            val kind = when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> ForegroundTracker.Kind.RESUMED
                UsageEvents.Event.MOVE_TO_BACKGROUND -> ForegroundTracker.Kind.PAUSED
                UsageEvents.Event.ACTIVITY_STOPPED -> ForegroundTracker.Kind.STOPPED
                UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> ForegroundTracker.Kind.RESET
                else -> null
            } ?: continue
            tracker.on(kind, e.packageName ?: "", e.className)
        }
    }

    private fun notification(until: Long): Notification = Notification.Builder(this, LockController.CH_LOCK)
        .setSmallIcon(R.drawable.ic_lock)
        .setContentTitle(Lang.wrap(this).getString(R.string.lock_active))
        .setContentText(Lang.wrap(this).let { it.getString(R.string.ends_at, Format.moment(it, until)) })
        .setContentIntent(LockController.openApp(this, 1))
        .setOngoing(true).build()

    private fun finish() {
        running = false
        handler.removeCallbacks(loop)
        overlay.hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        LockController.tick(applicationContext)
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        overlay.hide()
        super.onDestroy()
    }
}
