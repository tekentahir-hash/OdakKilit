package com.odakkilit.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/**
 * İsteğe bağlı "Ayarları koruma". Kilit sürerken Ayarlar gibi kilidi kaldırmaya yarayan ekranlar açıldığı anda ana ekrana döner.
 * Yalnızca açılan pencerenin hangi uygulamaya ait olduğunu görür; ekran içeriğini okuma yetkisi istenmez.
 */
class GuardService : AccessibilityService() {
    private var guarded: Set<String> = emptySet()
    private var tickAt = 0L

    override fun onServiceConnected() {
        guarded = Apps.guarded(this)
        instance = this
        LockController.tick(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (event.packageName?.toString() !in guarded || !Store.get(this).status().locked) return
        performGlobalAction(GLOBAL_ACTION_HOME)
        // Kilit servisi durdurulmuşsa yeniden başlatılır.
        if (SystemClock.elapsedRealtime() - tickAt > 5_000) {
            tickAt = SystemClock.elapsedRealtime()
            LockController.tick(applicationContext)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    companion object {
        /** Bağlı servis; koruma kapalıysa null. Yalnızca ana iş parçacığında kullanılır. */
        var instance: GuardService? = null
            private set
    }
}
