package com.odakkilit.app

/**
 * Kullanım olaylarından ekranda hangi uygulamaların olduğunu çıkarır.
 * Bölünmüş ekranda birden çok uygulama aynı anda "resumed" olabilir; hepsi raporlanır.
 */
class ForegroundTracker(private val helpers: () -> Set<String> = { emptySet() }) {
    enum class Kind { RESUMED, PAUSED, STOPPED, RESET }

    private val resumed = LinkedHashMap<String, String>()
    private val suspect = HashSet<String>()
    private var lastKey: String? = null
    private var lastPackage: String? = null

    /** Yardımcı pencereler sayılmadan en son öne gelen uygulama. */
    private var owner: String? = null

    fun on(kind: Kind, source: String, cls: String?) {
        val pkg = when {
            cls == null -> source
            source == GMS && quake.containsMatchIn(cls) -> ALERT
            isCallScreen(cls) -> CALL
            else -> source
        }
        val key = "$pkg/$cls"
        when (kind) {
            Kind.RESUMED -> {
                if (key != lastKey) {
                    suspect.forEach { resumed.remove(it) }
                    suspect.clear()
                }
                resumed[key] = pkg
                lastKey = key
                lastPackage = pkg
                if (pkg !in helpers() && pkg != ALERT && pkg != CALL) owner = pkg
            }
            Kind.PAUSED -> { resumed.remove(key); suspect.remove(key) }
            // Aynı sınıfın eski kopyası kapanıyor olabilir: son öne gelen hemen silinmez, sadece şüpheli sayılır.
            Kind.STOPPED -> if (key in resumed) { if (key == lastKey) suspect += key else resumed.remove(key) }
            Kind.RESET -> { resumed.clear(); suspect.clear(); lastKey = null; lastPackage = null; owner = null }
        }
    }

    fun current(): Set<String> =
        if (resumed.isNotEmpty()) resumed.values.toSet() else setOfNotNull(lastPackage)

    /** Ekrandakilerden kilidin önünde kalamayacak olanlar. [self] kilit uygulamasının kendisidir. */
    fun blocked(allowed: Set<String>, self: String): Set<String> {
        val helperOk = owner != self && owner in allowed
        return current().filterTo(HashSet()) { if (it in helpers()) !helperOk else it !in allowed }
    }

    companion object {
        private const val GMS = "com.google.android.gms"
        /** Google Play Hizmetleri'nin tam ekran deprem uyarısı; can güvenliği için engellenmez. */
        const val ALERT = "deprem-uyarisi"
        /** WhatsApp gibi uygulamaların arama ekranı; uygulama izinli olmasa da engellenmez. */
        const val CALL = "arama-ekrani"
        private val call = Regex("voip|webrtc|incall|incomingcall|callscreen|callactivity", RegexOption.IGNORE_CASE)
        private val notCall = Regex("setting|preference|history|log|link", RegexOption.IGNORE_CASE)
        fun isCallScreen(cls: String) = cls.substringAfterLast('.').let { call.containsMatchIn(it) && !notCall.containsMatchIn(it) }
        private val quake = Regex("quake|ealert|\\beew", RegexOption.IGNORE_CASE)
    }
}
