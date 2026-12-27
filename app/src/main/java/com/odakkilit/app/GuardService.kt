package com.odakkilit.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/**
 * İsteğe bağlı "Ayarları koruma". Kilit sürerken Ayarlar gibi kilidi kaldırmaya yarayan ekranlar açıldığı anda ana ekrana döner.
 * Yalnızca açılan pencerenin hangi uygulamaya ait olduğunu görür; ekran içeriğini okuma yetkisi istenmez.
 */
class GuardService : AccessibilityService() {
    private var guarded: Set<String> = emptySet()
    private var tickAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var front: String? = null
    private var tries = 0

    /** Sayfa yeni açılırken ilk istek boşa gidebilir; başka bir pencere öne gelene kadar yinelenir. */
    private val bounce = object : Runnable {
        override fun run() {
            performGlobalAction(GLOBAL_ACTION_HOME)
            if (++tries < 6) handler.postDelayed(this, 250)
        }
    }

    override fun onServiceConnected() {
        guarded = Apps.guarded(this)
        instance = this
        LockController.tick(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        front = event.packageName?.toString()
        handler.removeCallbacks(bounce)
        if (front !in guarded || !Store.get(this).status().locked) return
        tries = 0
        bounce.run()
        // Kilit servisi durdurulmuşsa yeniden başlatılır.
        if (SystemClock.elapsedRealtime() - tickAt > 5_000) {
            tickAt = SystemClock.elapsedRealtime()
            LockController.tick(applicationContext)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    companion object {
        /** Bağlı servis; koruma kapalıysa null. Yalnızca ana iş parçacığında kullanılır. */
        var instance: GuardService? = null
            private set
    }
}
