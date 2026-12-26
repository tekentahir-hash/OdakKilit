package com.odakkilit.app

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Permissions {
    fun usage(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }
    fun overlay(ctx: Context) = Settings.canDrawOverlays(ctx)
    fun battery(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    fun notifications(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    /** Kilidin çalışması için olmazsa olmazlar. */
    fun canLock(ctx: Context) = usage(ctx) && overlay(ctx)
}

object Format {
    private val tr: Locale = Locale.forLanguageTag("tr")
    fun minutes(m: Int) = "%02d:%02d".format(Locale.ROOT, m / 60, m % 60)
    /** Örn. "bugün 18:30", "yarın 07:00", "3 Mart Salı 09:00" */
    fun moment(ms: Long): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        val hm = t.format(DateTimeFormatter.ofPattern("HH:mm", tr))
        val today = LocalDate.now()
        return when (t.toLocalDate()) {
            today -> "bugün $hm"
            today.plusDays(1) -> "yarın $hm"
            else -> t.format(DateTimeFormatter.ofPattern("d MMMM EEEE", tr)) + " " + hm
        }
    }
    fun remaining(ms: Long): String {
        val s = (maxOf(0, ms) + 999) / 1000
        return "%02d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
    }
}

/** Kilit başlangıçlarını planlar, servisi başlatır ve kilit boyunca servisi ayakta tutar. */
object LockController {
    const val CH_LOCK = "lock"
    const val CH_INFO = "info"
    private const val DONATION_DELAY = 7 * LockMath.DAY

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LOCK, "Kilit durumu", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_INFO, "Bilgilendirme", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun openApp(ctx: Context, code: Int, donate: String? = null): PendingIntent =
        PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { donate?.let { putExtra("donate", it) } },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Durumu baştan değerlendirir. Açılışta, alarmda, yeniden başlatmada ve her ayar değişikliğinde çağrılır. */
    fun tick(ctx: Context) {
        channels(ctx)
        val store = Store.get(ctx)
        val now = System.currentTimeMillis()
        val status = store.status(now)
        if (status.locked) {
            // Servis sistemce durdurulursa en geç bir dakikada geri gelir.
            alarm(ctx, 2, minOf(now + 60_000, status.lockedUntil!!), wake = false)
            if (Permissions.canLock(ctx)) startService(ctx) else warnMissing(ctx)
        } else {
            status.nextStart?.let { alarm(ctx, 1, it, wake = true) } ?: cancel(ctx, 1)
            donation(ctx, store, now)
        }
    }

    private fun startService(ctx: Context) {
        try {
            ctx.startForegroundService(Intent(ctx, LockService::class.java))
        } catch (e: Exception) {
            Log.e("OdakKilit", "Servis başlatılamadı", e)
        }
    }

    private fun warnMissing(ctx: Context) = notify(
        ctx, 3, Notification.Builder(ctx, CH_INFO).setSmallIcon(R.drawable.ic_lock)
            .setContentTitle("Kilit çalışmıyor: izin eksik")
            .setContentText("Dokunup eksik izinleri verin.")
            .setContentIntent(openApp(ctx, 3)).setAutoCancel(true).build()
    )

    private fun donation(ctx: Context, store: Store, now: Long) {
        if (store.donationAsked) return
        val due = store.firstUse + DONATION_DELAY
        if (now < due) return alarm(ctx, 4, due, wake = false)
        if (!Permissions.notifications(ctx)) return
        store.donationAsked = true
        val b = Notification.Builder(ctx, CH_INFO).setSmallIcon(R.drawable.ic_lock)
            .setContentTitle("OdakKilit'i bir haftadır kullanıyorsunuz")
            .setContentText("İsterseniz tek seferlik küçük bir bağışla destek olabilirsiniz.")
            .setStyle(Notification.BigTextStyle().bigText("İsterseniz tek seferlik küçük bir bağışla destek olabilirsiniz. Bağış yapmasanız da uygulama tüm özellikleriyle ücretsiz ve reklamsız kalır. Bu bildirim bir daha gösterilmez."))
            .setContentIntent(openApp(ctx, 10, "")).setAutoCancel(true)
        Donation.PRODUCTS.forEachIndexed { i, p ->
            b.addAction(Notification.Action.Builder(null, p.fallbackPrice, openApp(ctx, 11 + i, p.id)).build())
        }
        notify(ctx, DONATION_NOTIFICATION, b.build())
    }

    const val DONATION_NOTIFICATION = 4

    private fun notify(ctx: Context, id: Int, n: Notification) =
        ctx.getSystemService(NotificationManager::class.java).notify(id, n)

    private fun pending(ctx: Context, code: Int) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, TickReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun cancel(ctx: Context, code: Int) = ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, code))

    @SuppressLint("MissingPermission")
    private fun alarm(ctx: Context, code: Int, at: Long, wake: Boolean) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val type = if (wake) AlarmManager.RTC_WAKEUP else AlarmManager.RTC
        // Pil muafiyeti verildiyse kesin alarm ayrıca izin istemez.
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(type, at, pending(ctx, code))
        else am.setAndAllowWhileIdle(type, at, pending(ctx, code))
    }
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = LockController.tick(ctx.applicationContext)
}
