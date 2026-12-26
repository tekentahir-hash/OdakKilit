package com.odakkilit.app

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/** Uygulama dili. Seçim yapılmadıysa telefonun dili, o da desteklenmiyorsa İngilizce kullanılır. */
object Lang {
    /** Dil kodu ve kendi dilindeki adı. */
    val ALL = listOf(
        "tr" to "Türkçe", "ar" to "العربية", "fa" to "فارسی", "en" to "English",
        "zh" to "中文", "hi" to "हिन्दी", "es" to "Español", "fr" to "Français",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lang", Context.MODE_PRIVATE)

    fun current(ctx: Context): String {
        val codes = ALL.map { it.first }
        prefs(ctx).getString("code", null)?.takeIf { it in codes }?.let { return it }
        val system = Resources.getSystem().configuration.locales
        return (0 until system.size()).map { system[it].language }.firstOrNull { it in codes } ?: "en"
    }

    fun set(ctx: Context, code: String) {
        prefs(ctx).edit().putString("code", code).commit()
    }

    /** Metinleri seçili dilde veren bağlam. */
    fun wrap(ctx: Context): Context = ctx.createConfigurationContext(Configuration().apply {
        fontScale = 0f // 0: telefonun yazı boyutu ayarı korunur
        setLocale(Locale.forLanguageTag(current(ctx)))
    })
}
