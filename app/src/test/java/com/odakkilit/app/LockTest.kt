package com.odakkilit.app

import com.odakkilit.app.ForegroundTracker.Kind.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LockTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private fun t(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private fun weekly(days: Set<Int>, a: Int, b: Int) = Schedule(1, Repeat.WEEKLY, days, a * 60, b * 60)
    private val all = (1..7).toSet()

    // 2026-12-28 Pazartesi
    @Test fun weeklyWindow() {
        val s = listOf(weekly(setOf(1), 9, 17))
        assertNull(LockMath.status(s, emptyList(), t("2026-12-28T08:59:59"), zone).lockedUntil)
        assertEquals(t("2026-12-28T09:00"), LockMath.status(s, emptyList(), t("2026-12-28T08:00"), zone).nextStart)
        assertEquals(t("2026-12-28T17:00"), LockMath.status(s, emptyList(), t("2026-12-28T09:00"), zone).lockedUntil)
        assertNull(LockMath.status(s, emptyList(), t("2026-12-28T17:00"), zone).lockedUntil)
        assertNull(LockMath.status(s, emptyList(), t("2026-12-29T10:00"), zone).lockedUntil)
    }

    @Test fun overnightBelongsToStartDay() {
        val s = listOf(weekly(setOf(1), 22, 7))
        assertEquals(t("2026-12-29T07:00"), LockMath.status(s, emptyList(), t("2026-12-29T03:00"), zone).lockedUntil)
        assertFalse(LockMath.status(s, emptyList(), t("2026-12-28T03:00"), zone).locked)
    }

    @Test fun monthlySkipsShortMonths() {
        val s = listOf(Schedule(1, Repeat.MONTHLY, setOf(31), 600, 660))
        assertEquals(t("2027-03-31T10:00"), LockMath.status(s, emptyList(), t("2027-02-01T00:00"), zone).nextStart)
    }

    @Test fun disabledIgnored() =
        assertFalse(LockMath.status(listOf(weekly(all, 0, 23).copy(enabled = false)), emptyList(), t("2026-12-28T10:00"), zone).locked)

    @Test fun limitAllows23RejectsMore() {
        val now = t("2026-12-28T10:00")
        assertTrue(LockMath.withinLimit(listOf(weekly(all, 0, 23)), emptyList(), now, zone))
        assertTrue(LockMath.withinLimit(listOf(weekly(all, 12, 11)), emptyList(), now, zone))
        assertFalse(LockMath.withinLimit(listOf(weekly(all, 0, 12), weekly(all, 12, 0)), emptyList(), now, zone))
        assertFalse(LockMath.withinLimit(listOf(Schedule(1, Repeat.WEEKLY, all, 0, 23 * 60 + 1)), emptyList(), now, zone))
        // Hızlı kilit + plan birlikte
        assertFalse(LockMath.withinLimit(listOf(weekly(setOf(2), 0, 20)), listOf(Span(now, t("2026-12-29T00:00"))), now, zone))
        assertTrue(LockMath.withinLimit(listOf(weekly(setOf(2), 0, 8)), listOf(Span(now, t("2026-12-29T00:00"))), now, zone))
    }

    @Test fun continuousLockIsAlwaysCapped() {
        val s = listOf(weekly(setOf(1), 0, 12), weekly(setOf(1), 12, 0))
        assertEquals(t("2026-12-28T23:00"), LockMath.status(s, emptyList(), t("2026-12-28T10:00"), zone).lockedUntil)
        assertFalse(LockMath.status(s, emptyList(), t("2026-12-28T23:30"), zone).locked)
    }

    @Test fun trackerNormalAndSplitScreen() {
        val f = ForegroundTracker()
        f.on(RESUMED, "a", "A"); f.on(PAUSED, "a", "A")
        assertEquals(setOf("a"), f.current())
        f.on(RESUMED, "b", "B"); f.on(STOPPED, "a", "A")
        assertEquals(setOf("b"), f.current())
        f.on(RESUMED, "c", "C")
        assertEquals(setOf("b", "c"), f.current())
    }

    @Test fun trackerNewInstanceAndCrash() {
        val f = ForegroundTracker()
        f.on(RESUMED, "a", "A"); f.on(PAUSED, "a", "A"); f.on(RESUMED, "a", "A"); f.on(STOPPED, "a", "A")
        assertEquals(setOf("a"), f.current())
        f.on(RESUMED, "home", "H")
        assertEquals(setOf("home"), f.current())
    }

    @Test fun helperWindowsNeedAllowedOwner() {
        val gms = "com.google.android.gms"; val ok = setOf("clock", "me", ForegroundTracker.ALERT)
        val f = ForegroundTracker { setOf(gms) }
        fun open(p: String, c: String = "X") { f.on(RESUMED, p, c); }
        fun leave(p: String, c: String = "X") = f.on(PAUSED, p, c)
        // Ana ekrandayken kendiliğinden açılan pencere engellenir.
        open("home"); leave("home"); open(gms)
        assertEquals(setOf(gms), f.blocked(ok, "me"))
        // İzinli uygulamanın içinden açılan pencere kalır.
        leave(gms); open("clock"); leave("clock"); open(gms)
        assertEquals(emptySet<String>(), f.blocked(ok, "me"))
        // Ana ekrana dönülünce hak biter; kilit uygulamasının kendisi de hak vermez.
        leave(gms); open("home"); leave("home"); open(gms)
        assertEquals(setOf(gms), f.blocked(ok, "me"))
        leave(gms); open("me"); leave("me"); open(gms)
        assertEquals(setOf(gms), f.blocked(ok, "me"))
        // Deprem uyarısı engellenmez.
        leave(gms); open("home"); leave("home"); open(gms, "com.google.android.gms.location.quake.ealert.AlertActivity")
        assertEquals(emptySet<String>(), f.blocked(ok, "me"))
    }

    @Test fun alarmGateSounding() {
        val g = AlarmGate(); val m = 60_000L
        assertFalse(g.update(0, 10 * m, false))
        assertTrue(g.update(10 * m, null, false)) // saati geldi, ses henüz başlamadı
        assertTrue(g.update(10 * m + 500, null, true)); assertTrue(g.scheduled)
        assertTrue(g.update(10 * m + 2_000, null, false)) // kısa ara
        assertFalse(g.update(10 * m + 4_000, null, false)) // kapatıldı
        assertFalse(g.update(11 * m, null, false))
        assertTrue(g.update(20 * m, null, true)) // sayaç: saati bilinmez, sesi duyulur
        assertFalse(g.scheduled)
    }

    @Test fun alarmGateSilentAndCancelled() {
        val m = 60_000L
        val silent = AlarmGate()
        silent.update(0, 10 * m, false)
        assertTrue(silent.update(12 * m, null, false))
        assertFalse(silent.update(13 * m, null, false))
        val cancelled = AlarmGate()
        cancelled.update(0, 10 * m, false); cancelled.update(5 * m, null, false)
        assertFalse(cancelled.update(10 * m, null, false))
    }
}
