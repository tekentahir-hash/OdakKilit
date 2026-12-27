package com.odakkilit.app

/**
 * Alarmın çaldığı süreyi izler; saat uygulaması yalnızca bu sürede kilidin önüne geçebilir.
 * Sesli alarm ve sayaç sesinden, yalnızca titreyen alarm ise kurulu saatinden anlaşılır.
 */
class AlarmGate {
    private var due: Long? = null
    private var openUntil = 0L
    private var lastSound: Long? = null

    /** Çalan, saati gelmiş kurulu bir alarm mı; sayaç gibi yalnızca sesinden anlaşılanlarda false. */
    var scheduled = false
        private set

    /** [next] sıradaki alarmın saati, [sounding] şu an alarm sesi çalıp çalmadığı. */
    fun update(now: Long, next: Long?, sounding: Boolean): Boolean {
        val d = due
        if (d == null || d > now) due = next
        else {
            if (now - d < SILENT_LIMIT) { openUntil = d + SILENT_LIMIT; scheduled = true }
            due = next?.takeIf { it > now }
        }
        due?.let { if (it <= now) due = null }
        if (sounding) lastSound = now
        val last = lastSound ?: return (now < openUntil).also { if (!it) scheduled = false }
        // Ses kısa aralarla kesilebilir; susup kaldıysa alarm kapatılmıştır.
        if (now - last in 0 until GAP) return true
        lastSound = null
        openUntil = 0
        scheduled = false
        return false
    }

    companion object {
        /** Ses hiç duyulmazsa (yalnızca titreşim) tanınan süre. */
        const val SILENT_LIMIT = 3 * 60_000L
        const val GAP = 3_000L
    }
}
