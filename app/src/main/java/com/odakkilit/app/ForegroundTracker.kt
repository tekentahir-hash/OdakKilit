package com.odakkilit.app

/**
 * Kullanım olaylarından ekranda hangi uygulamaların olduğunu çıkarır.
 * Bölünmüş ekranda birden çok uygulama aynı anda "resumed" olabilir; hepsi raporlanır.
 */
class ForegroundTracker {
    enum class Kind { RESUMED, PAUSED, STOPPED, RESET }

    private val resumed = LinkedHashMap<String, String>()
    private val suspect = HashSet<String>()
    private var lastKey: String? = null
    private var lastPackage: String? = null

    fun on(kind: Kind, pkg: String, cls: String?) {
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
            }
            Kind.PAUSED -> { resumed.remove(key); suspect.remove(key) }
            // Aynı sınıfın eski kopyası kapanıyor olabilir: son öne gelen hemen silinmez, sadece şüpheli sayılır.
            Kind.STOPPED -> if (key in resumed) { if (key == lastKey) suspect += key else resumed.remove(key) }
            Kind.RESET -> { resumed.clear(); suspect.clear(); lastKey = null; lastPackage = null }
        }
    }

    fun current(): Set<String> =
        if (resumed.isNotEmpty()) resumed.values.toSet() else setOfNotNull(lastPackage)
}
