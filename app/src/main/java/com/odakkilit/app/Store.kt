package com.odakkilit.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/** Tüm ayarlar. Kilit etkinken hiçbir ayar değiştirilemez; kontrol burada, tek noktada yapılır. */
class Store private constructor(private val prefs: SharedPreferences) {
    enum class Result { OK, LOCKED, LIMIT }

    val allowed: Set<String> get() = prefs.getStringSet("allowed", emptySet())!!.toSet()

    val schedules: List<Schedule>
        get() = JSONArray(prefs.getString("schedules", "[]")).objects().map { o ->
            val days = o.getJSONArray("days")
            Schedule(
                o.getLong("id"), Repeat.valueOf(o.getString("repeat")),
                (0 until days.length()).map { days.getInt(it) }.toSet(),
                o.getInt("start"), o.getInt("end"), o.getBoolean("enabled"),
            )
        }

    private val quick: List<Span>
        get() = JSONArray(prefs.getString("quick", "[]")).objects().map { Span(it.getLong("start"), it.getLong("end")) }

    /** İlk açılış anı; bağış bildirimi bundan bir hafta sonra bir kez gösterilir. */
    val firstUse: Long
        get() = prefs.getLong("firstUse", 0L).takeIf { it > 0 }
            ?: System.currentTimeMillis().also { prefs.edit().putLong("firstUse", it).apply() }

    var donationAsked: Boolean
        get() = prefs.getBoolean("donationAsked", false)
        set(v) = prefs.edit().putBoolean("donationAsked", v).apply()

    fun status(now: Long = System.currentTimeMillis()) =
        LockMath.status(schedules, quick, now, ZoneId.systemDefault())

    @Synchronized
    fun setAllowed(packages: Set<String>): Result {
        if (status().locked) return Result.LOCKED
        prefs.edit().putStringSet("allowed", packages).commit()
        return Result.OK
    }

    @Synchronized
    fun setSchedules(list: List<Schedule>): Result {
        val now = System.currentTimeMillis()
        if (status(now).locked) return Result.LOCKED
        if (!LockMath.withinLimit(list, quick, now, ZoneId.systemDefault())) return Result.LIMIT
        val json = JSONArray()
        list.forEach {
            json.put(
                JSONObject().put("id", it.id).put("repeat", it.repeat.name).put("days", JSONArray(it.days.sorted()))
                    .put("start", it.start).put("end", it.end).put("enabled", it.enabled)
            )
        }
        prefs.edit().putString("schedules", json.toString()).commit()
        return Result.OK
    }

    /** Bu plan listesi kaydedilirse kilit hemen başlar mı? */
    fun wouldLockNow(list: List<Schedule>) =
        LockMath.status(list, quick, System.currentTimeMillis(), ZoneId.systemDefault()).lockedUntil

    @Synchronized
    fun startQuick(until: Long): Result {
        val now = System.currentTimeMillis()
        if (status(now).locked) return Result.LOCKED
        if (until <= now || until - now > LockMath.MAX_LOCK) return Result.LIMIT
        val next = quick.filter { it.end > now - 2 * LockMath.DAY } + Span(now, until)
        if (!LockMath.withinLimit(schedules, next, now, ZoneId.systemDefault())) return Result.LIMIT
        val json = JSONArray()
        next.forEach { json.put(JSONObject().put("start", it.start).put("end", it.end)) }
        prefs.edit().putString("quick", json.toString()).commit()
        return Result.OK
    }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(ctx: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(ctx.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)).also { instance = it }
        }
        private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    }
}
