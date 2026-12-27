package com.odakkilit.app

import android.app.AlarmManager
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
import android.provider.AlarmClock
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
    private val alarm = AlarmGate()
    private var clocks: Set<String> = emptySet()
    /** Sıradaki alarmı kuran uygulama. */
    private var alarmOwner: String? = null
    private var home: String? = null
    private var until = 0L
    private var lastKick = 0L
    private var packagesAt = 0L
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LockController.channels(this)
        overlay = LockOverlay(this) { turnOffAlarm() }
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
            handler.postDelayed(this, if (interactive) 250 else 1500)
        }
    }

    private fun enforce(now: Long) {
        if (SystemClock.elapsedRealtime() - packagesAt > 60_000) refreshPackages()
        readEvents(now)
        // Telefon çalarken hiçbir şey çağrının önüne geçmez.
        if (getSystemService(AudioManager::class.java).mode == AudioManager.MODE_RINGTONE) return overlay.hide()
        val front = tracker.current()
        val ringing = alarmRinging(now)
        val blocked = tracker.blocked(if (ringing) allowed + alarmApps() else allowed, packageName)
        if (front.isNotEmpty() && blocked.isEmpty()) return overlay.hide()
        overlay.show(until, ringing)
        // Ayarlar gibi bazı ekranlar üstteki pencereleri gizleyebildiği için uygulama ayrıca arka plana atılır.
        if (blocked.any { it != home } && SystemClock.elapsedRealtime() - lastKick > 700) {
            lastKick = SystemClock.elapsedRealtime()
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun alarmSounding() = getSystemService(AudioManager::class.java).activePlaybackConfigurations
        .any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }

    private fun alarmRinging(now: Long): Boolean {
        val next = getSystemService(AlarmManager::class.java).nextAlarmClock
        val on = alarm.update(now, next?.triggerTime, alarmSounding())
        // Çalan alarmın sahibi, alarm bitene kadar sıradaki alarmınkiyle değiştirilmez.
        if (!on && next != null) alarmOwner = next.showIntent?.creatorPackage
        return on
    }

    private fun alarmApps() = clocks + setOfNotNull(alarmOwner)

    /**
     * Önce saat uygulamasından çalan alarmı kapatması istenir; ses sürerse uygulamanın kendisi açılır.
     * "Sıradaki" araması çalan alarm yoksa ileriki bir alarmı kapatır; bu yüzden yalnızca kurulu alarm çalarken istenir.
     */
    private fun turnOffAlarm() {
        val app = alarmOwner ?: clocks.firstOrNull() ?: return
        val dismiss = Intent(AlarmClock.ACTION_DISMISS_ALARM).setPackage(app)
            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = packageManager.getLaunchIntentForPackage(app)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val asked = alarm.scheduled && alarmSounding() && runCatching { startActivity(dismiss) }.isSuccess
        handler.postDelayed({
            if (open != null && (!asked || alarmSounding())) runCatching { startActivity(open) }
        }, if (asked) 2000 else 0)
    }

    private fun refreshPackages() {
        packagesAt = SystemClock.elapsedRealtime()
        val chosen = Store.get(this).allowed
        allowed = Apps.effectiveAllowed(this, chosen)
        helpers = Apps.helpers - chosen
        home = Apps.defaultHome(this)
        clocks = Apps.clocks(this)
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
