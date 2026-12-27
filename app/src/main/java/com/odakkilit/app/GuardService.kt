package com.odakkilit.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent

/**
 * İsteğe bağlı "Ayarları koruma". Kilit sürerken Ayarlar gibi kilidi kaldırmaya yarayan ekranlar açıldığı anda
 * üstlerini dokunulamaz bir kalkanla örter ve ana ekrana döner.
 * Yalnızca açılan pencerenin hangi uygulamaya ait olduğunu görür; ekran içeriğini okuma yetkisi istenmez.
 */
class GuardService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var guarded: Set<String> = emptySet()
    private var tickAt = 0L
    private var shield: View? = null
    private var shieldAt = 0L

    /** Sayfa yeni açılırken ilk istek boşa gidebilir; başka bir pencere öne gelene kadar yinelenir. */
    private val bounce = object : Runnable {
        override fun run() {
            if (shieldAt != 0L && SystemClock.elapsedRealtime() - shieldAt > MAX_SHIELD) return release()
            performGlobalAction(GLOBAL_ACTION_HOME)
            handler.postDelayed(this, 600)
        }
    }

    override fun onServiceConnected() {
        guarded = Apps.guarded(this)
        instance = this
        LockController.tick(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui") return
        if (pkg !in guarded || !Store.get(this).status().locked) return release()
        cover()
        handler.removeCallbacks(bounce)
        bounce.run()
        // Kilit servisi durdurulmuşsa yeniden başlatılır.
        if (SystemClock.elapsedRealtime() - tickAt > 5_000) {
            tickAt = SystemClock.elapsedRealtime()
            LockController.tick(applicationContext)
        }
    }

    /** İzin sayfaları sıradan üst pencereleri gizler; erişilebilirlik penceresi gizlenmez ve dokunuşları tutar. */
    private fun cover() {
        shieldAt = SystemClock.elapsedRealtime()
        if (shield != null) return
        val view = View(this).apply {
            setBackgroundColor(Color.rgb(14, 27, 38))
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val lp = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.OPAQUE,
        ).apply {
            title = "OzgurKalKalkan"
            if (Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        try {
            getSystemService(WindowManager::class.java).addView(view, lp)
            shield = view
        } catch (e: Exception) {
            Log.e("OdakKilit", "Kalkan açılamadı", e)
        }
    }

    private fun release() {
        handler.removeCallbacks(bounce)
        shieldAt = 0
        shield?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeViewImmediate(v) } }
        shield = null
    }

    /** Kilit servisi önde korunan bir ekran kalmadığını gördüğünde çağırır; kullanım kaydı biraz geç gelebildiği için beklenir. */
    fun clear() {
        if (shieldAt != 0L && SystemClock.elapsedRealtime() - shieldAt > 1_500) release()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    companion object {
        private const val MAX_SHIELD = 10_000L

        /** Bağlı servis; koruma kapalıysa null. Yalnızca ana iş parçacığında kullanılır. */
        var instance: GuardService? = null
            private set
    }
}
