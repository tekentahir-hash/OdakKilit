package com.odakkilit.app

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

enum class Repeat { WEEKLY, MONTHLY }

/** Tekrarlayan kilit planı. [end] <= [start] ise bitiş ertesi güne sarkar. Dakikalar gece yarısından itibarendir. */
data class Schedule(
    val id: Long,
    val repeat: Repeat,
    /** WEEKLY: 1 (Pzt)..7 (Paz), MONTHLY: 1..31 */
    val days: Set<Int>,
    val start: Int,
    val end: Int,
    val enabled: Boolean = true,
) {
    val lengthMinutes: Int get() = if (end > start) end - start else end + 1440 - start

    fun runsOn(date: LocalDate) = when (repeat) {
        Repeat.WEEKLY -> date.dayOfWeek.value in days
        Repeat.MONTHLY -> date.dayOfMonth in days
    }
}

/** Başı dahil, sonu hariç zaman aralığı (epoch ms). */
data class Span(val start: Long, val end: Long)

data class LockStatus(val lockedUntil: Long?, val nextStart: Long?) {
    val locked get() = lockedUntil != null
}

object LockMath {
    const val HOUR = 3_600_000L
    const val DAY = 24 * HOUR
    const val MAX_LOCK = 23 * HOUR
    const val MAX_MINUTES = 23 * 60

    private fun spans(schedules: List<Schedule>, from: LocalDate, days: Int, zone: ZoneId): List<Span> {
        val out = ArrayList<Span>()
        for (i in 0 until days) {
            val date = from.plusDays(i.toLong())
            for (s in schedules) if (s.enabled && s.runsOn(date)) {
                val a = date.atStartOfDay().plusMinutes(s.start.toLong())
                val b = a.plusMinutes(s.lengthMinutes.toLong())
                out += Span(a.atZone(zone).toInstant().toEpochMilli(), b.atZone(zone).toInstant().toEpochMilli())
            }
        }
        return out
    }

    fun merge(spans: List<Span>): List<Span> {
        val out = ArrayList<Span>()
        for (s in spans.filter { it.end > it.start }.sortedBy { it.start }) {
            val last = out.lastOrNull()
            if (last != null && s.start <= last.end) out[out.size - 1] = Span(last.start, maxOf(last.end, s.end))
            else out += s
        }
        return out
    }

    /** Şu anki durum. Ne olursa olsun hiçbir kesintisiz kilit 23 saati aşamaz. */
    fun status(schedules: List<Schedule>, quick: List<Span>, now: Long, zone: ZoneId): LockStatus {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val merged = merge(spans(schedules, today.minusDays(4), 75, zone) + quick)
            .map { Span(it.start, minOf(it.end, it.start + MAX_LOCK)) }
        return LockStatus(
            lockedUntil = merged.firstOrNull { now >= it.start && now < it.end }?.end,
            nextStart = merged.firstOrNull { it.start > now }?.start,
        )
    }

    /** Herhangi bir 24 saatlik dilimde en az 1 saat açık kalınıyor mu? */
    fun withinLimit(schedules: List<Schedule>, quick: List<Span>, now: Long, zone: ZoneId): Boolean {
        // Yaz saati geçişleri sonucu etkilemesin diye duvar saati UTC gibi ele alınır.
        fun wall(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone).toInstant(ZoneOffset.UTC).toEpochMilli()
        val from = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(1)
        val all = merge(spans(schedules, from, 400, ZoneOffset.UTC) + quick.map { Span(wall(it.start), wall(it.end)) })
        fun lockedIn(a: Long, firstIndex: Int): Long {
            var sum = 0L
            var i = firstIndex
            while (i < all.size && all[i].start < a + DAY) {
                sum += maxOf(0, minOf(all[i].end, a + DAY) - maxOf(all[i].start, a))
                i++
            }
            return sum
        }
        // En kötü pencere ya bir kilidin başında başlar ya da bir kilidin sonunda biter.
        var lo = 0
        for (i in all.indices) {
            if (lockedIn(all[i].start, i) > MAX_LOCK) return false
            val a = all[i].end - DAY
            while (all[lo].end <= a) lo++
            if (lockedIn(a, lo) > MAX_LOCK) return false
        }
        return true
    }
}
