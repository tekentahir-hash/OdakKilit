package com.odakkilit.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager

data class AppInfo(val pkg: String, val label: String, val icon: Drawable)

object Apps {
    private val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /**
     * İzin sorusu, paylaşım/dosya seçici, Google hesap pencereleri gibi yardımcı ekranlar.
     * Tek başlarına kilidin önüne geçemez; yalnızca izinli bir uygulamanın içinden açılınca görünürler.
     */
    val helpers = setOf(
        "android", "com.google.android.permissioncontroller", "com.android.permissioncontroller",
        "com.android.intentresolver", "com.google.android.gms",
        "com.google.android.documentsui", "com.android.documentsui",
        "com.google.android.providers.media.module", "com.android.providers.media.module",
    )

    /** Her koşulda açık kalan sistem ekranları: çağrı, acil durum ve afet uyarıları. */
    private val system = setOf(
        "com.android.systemui", "com.android.phone", "com.android.server.telecom", ForegroundTracker.ALERT, ForegroundTracker.CALL,
        "com.android.emergency", "com.google.android.apps.safetyhub", "com.sec.android.app.safetyassurance",
        "com.google.android.cellbroadcastreceiver", "com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver.module", "com.android.cellbroadcastreceiver.module",
        "com.android.incallui", "com.samsung.android.incallui", "com.samsung.android.app.telephonyui",
    )

    /** Kilidi kaldırmaya yarayacağı için izinli listesine hiç eklenemeyenler. */
    private val forbidden = setOf(
        "com.android.settings", "com.android.vending", "com.samsung.accessibility",
        "com.android.settings.intelligence", "com.google.android.settings.intelligence",
        "com.google.android.packageinstaller", "com.android.packageinstaller", "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller", "com.miui.securitycenter", "com.miui.notification", "com.xiaomi.misettings", "com.miui.powerkeeper", "com.samsung.android.lool",
        "com.sec.android.app.samsungapps", "com.xiaomi.mipicks", "com.huawei.appmarket", "com.huawei.systemmanager",
        "com.coloros.safecenter", "com.oplus.safecenter", "com.heytap.market",
    )

    fun defaultHome(ctx: Context): String? =
        ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    fun dialer(ctx: Context): String? = ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    private fun isSystem(info: ApplicationInfo?) = info != null && info.flags and ApplicationInfo.FLAG_SYSTEM != 0

    /** Arama yapma ve çağrı alma için her koşulda açık kalan uygulamalar (telefon, çağrı ekranı, rehber). */
    fun phonePackages(ctx: Context): Set<String> {
        val pm = ctx.packageManager
        val out = HashSet<String>()
        dialer(ctx)?.let { out += it }
        pm.queryIntentActivities(Intent(Intent.ACTION_DIAL), 0)
            .filter { isSystem(it.activityInfo.applicationInfo) }.forEach { out += it.activityInfo.packageName }
        pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI), 0)
            .filter { isSystem(it.activityInfo.applicationInfo) }.forEach { out += it.activityInfo.packageName }
        pm.queryIntentServices(Intent("android.telecom.InCallService"), PackageManager.GET_META_DATA)
            .filter {
                isSystem(it.serviceInfo.applicationInfo) &&
                    it.serviceInfo.metaData?.getBoolean("android.telecom.IN_CALL_SERVICE_UI") == true
            }.forEach { out += it.serviceInfo.packageName }
        return out - forbidden
    }

    /** Telefonla gelen saat uygulaması; alarm çalınca kapatılabilsin diye baştan izinli gelir. */
    fun clocks(ctx: Context): Set<String> =
        ctx.packageManager.queryIntentActivities(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0)
            .filter { isSystem(it.activityInfo.applicationInfo) }.map { it.activityInfo.packageName }.toSet() - forbidden

    /** Kilidi kaldırmaya yarayan ekranlar: Ayarlar, uygulama kaldırma, telefon yöneticileri, mağazalar. */
    fun guarded(ctx: Context): Set<String> {
        // Bazı markalarda bu sayfalar Ayarlar'dan ayrı uygulamalardadır.
        val pages = listOf(
            Settings.ACTION_SETTINGS, Settings.ACTION_ACCESSIBILITY_SETTINGS, Settings.ACTION_USAGE_ACCESS_SETTINGS,
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Settings.ACTION_APP_NOTIFICATION_SETTINGS, "android.settings.NOTIFICATION_SETTINGS",
        )
        val self = Uri.parse("package:${ctx.packageName}")
        val owners = pages.flatMap { listOf(Intent(it), Intent(it, self)) }
            .mapNotNull { ctx.packageManager.resolveActivity(it, 0)?.activityInfo?.packageName }
        return forbidden + (owners - "android")
    }

    private fun blockedForever(ctx: Context): Set<String> {
        val pm = ctx.packageManager
        val out = HashSet(guarded(ctx))
        pm.queryIntentActivities(home, 0).forEach { out += it.activityInfo.packageName }
        return out
    }

    /** Kilit sırasında geçerli tam izin kümesi. */
    fun effectiveAllowed(ctx: Context, chosen: Set<String>): Set<String> =
        (chosen - blockedForever(ctx)) + system + phonePackages(ctx) + ctx.packageName

    /** Kullanıcının izin listesine ekleyebileceği uygulamalar. */
    fun selectable(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val hidden = blockedForever(ctx) + phonePackages(ctx) + ctx.packageName
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName !in hidden }
            .map { AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
            .sortedWith(compareBy(java.text.Collator.getInstance(java.util.Locale.forLanguageTag("tr"))) { it.label })
    }

    fun openDialer(ctx: Context) =
        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")).setPackage(dialer(ctx)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
