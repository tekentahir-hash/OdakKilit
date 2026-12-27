package com.odakkilit.app

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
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
    val xiaomi = Build.MANUFACTURER.lowercase(Locale.ROOT) in setOf("xiaomi", "redmi", "poco")
    /**
     * Xiaomi'nin "arka planda açılır pencere" izni; kapalıyken kilit, açılan uygulamayı arka plana atamaz.
     * Resmî bir sorgusu olmadığı için durum okunamazsa null döner.
     */
    fun popup(ctx: Context): Boolean? = if (!xiaomi) true else runCatching {
        val check = AppOpsManager::class.java.getMethod("checkOpNoThrow", Int::class.java, Int::class.java, String::class.java)
        check.invoke(ctx.getSystemService(AppOpsManager::class.java), 10021, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }.getOrNull()
    /** Kilidin çalışması için olmazsa olmazlar. */
    fun canLock(ctx: Context) = usage(ctx) && (overlay(ctx) || guard(ctx))
    /** Bu sürümde "Ayarları koruma" var mı; siteden indirilen APK'da yoktur. */
    fun hasGuard(ctx: Context) = runCatching { ctx.packageManager.getServiceInfo(ComponentName(ctx, GuardService::class.java), 0) }.isSuccess
    /** "Ayarları koruma" (erişilebilirlik hizmeti) açık mı. */
    fun guard(ctx: Context): Boolean {
        if (!hasGuard(ctx)) return false
        val own = ComponentName(ctx, GuardService::class.java)
        return Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == own }
    }
}

object Format {
    private val Context.locale: Locale get() = resources.configuration.locales[0]

    /** Rakamları dilin kendi rakamlarına çevirir (Arapça ve Farsça). */
    fun digits(ctx: Context, text: String): String {
        val zero = when (ctx.locale.language) { "ar" -> '٠'; "fa" -> '۰'; else -> return text }
        return text.map { if (it in '0'..'9') zero + (it - '0') else it }.joinToString("")
    }
    fun number(ctx: Context, n: Int) = digits(ctx, n.toString())
    fun minutes(ctx: Context, m: Int) = digits(ctx, "%02d:%02d".format(Locale.ROOT, m / 60, m % 60))
    /** Örn. "bugün 18:30", "yarın 07:00", "3 Mart Salı 09:00" */
    fun moment(ctx: Context, ms: Long): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        val hm = minutes(ctx, t.hour * 60 + t.minute)
        val today = LocalDate.now()
        return when (t.toLocalDate()) {
            today -> ctx.getString(R.string.today, hm)
            today.plusDays(1) -> ctx.getString(R.string.tomorrow, hm)
            else -> {
                val pattern = DateFormat.getBestDateTimePattern(ctx.locale, "EEEEdMMMM")
                digits(ctx, t.format(DateTimeFormatter.ofPattern(pattern, ctx.locale))) + " " + hm
            }
        }
    }
    fun remaining(ctx: Context, ms: Long): String {
        val s = (maxOf(0, ms) + 999) / 1000
        return digits(ctx, "%02d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60))
    }
    fun duration(ctx: Context, minutes: Int): String {
        fun part(id: Int, n: Int) = if (n > 0) ctx.resources.getQuantityString(id, n, number(ctx, n)) else null
        return listOfNotNull(part(R.plurals.hours, minutes / 60), part(R.plurals.minutes, minutes % 60)).joinToString(" ")
    }
    fun days(ctx: Context, s: Schedule): String {
        val sep = ctx.getString(R.string.list_sep)
        return when {
            s.repeat == Repeat.MONTHLY -> ctx.getString(R.string.month_list, s.days.sorted().joinToString(sep) { number(ctx, it) })
            s.days.size == 7 -> ctx.getString(R.string.every_day)
            s.days == setOf(1, 2, 3, 4, 5) -> ctx.getString(R.string.weekdays)
            s.days == setOf(6, 7) -> ctx.getString(R.string.weekend)
            else -> s.days.sorted().joinToString(sep) { dayName(ctx, it) }
        }
    }
    fun dayName(ctx: Context, day: Int): String = DayOfWeek.of(day).getDisplayName(TextStyle.SHORT_STANDALONE, ctx.locale)
}

/** Kilit başlangıçlarını planlar, servisi başlatır ve kilit boyunca servisi ayakta tutar. */
object LockController {
    const val CH_LOCK = "lock"
    const val CH_INFO = "info"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val text = Lang.wrap(ctx)
        nm.createNotificationChannel(NotificationChannel(CH_LOCK, text.getString(R.string.ch_lock), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_INFO, text.getString(R.string.ch_info), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun openApp(ctx: Context, code: Int): PendingIntent =
        PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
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
            .setContentTitle(Lang.wrap(ctx).getString(R.string.warn_title))
            .setContentText(Lang.wrap(ctx).getString(R.string.warn_text))
            .setContentIntent(openApp(ctx, 3)).setAutoCancel(true).build()
    )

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
