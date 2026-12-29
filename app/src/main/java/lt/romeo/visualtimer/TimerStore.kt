package lt.romeo.visualtimer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists timers in SharedPreferences as JSON (no extra dependency needed) and
 * exposes them as a StateFlow so the UI refreshes even when an alarm fired
 * while the app was open.
 */
object TimerStore {
    private const val PREFS = "visualtimers"
    private const val KEY = "timers_json"

    private val _timers = MutableStateFlow<List<TimerItem>>(emptyList())
    val timers: StateFlow<List<TimerItem>> = _timers.asStateFlow()

    @Volatile private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: "[]"
        _timers.value = parse(raw)
    }

    /** All timers, including ones already expired (caller decides what to do). */
    fun all(): List<TimerItem> = _timers.value

    fun byId(id: Long): TimerItem? = _timers.value.firstOrNull { it.id == id }

    fun upsert(context: Context, timer: TimerItem) {
        val list = _timers.value.filterNot { it.id == timer.id } + timer
        save(context, list.sortedBy { it.endAtMillis })
    }

    fun remove(context: Context, id: Long) {
        save(context, _timers.value.filterNot { it.id == id })
    }

    fun removeExpired(context: Context, nowMillis: Long) {
        val kept = _timers.value.filter { it.isPaused || it.endAtMillis > nowMillis }
        if (kept.size != _timers.value.size) save(context, kept)
    }

    private fun save(context: Context, list: List<TimerItem>) {
        _timers.value = list
        // commit() (not apply()): must reach disk before the process can be killed.
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, serialize(list)).commit()
    }

    private fun serialize(list: List<TimerItem>): String {
        val arr = JSONArray()
        for (t in list) {
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("label", t.label)
                put("end", t.endAtMillis)
                put("total", t.totalMillis)
                put("created", t.createdAtMillis)
                if (t.pausedRemainingMillis != null) put("pausedRem", t.pausedRemainingMillis)
            })
        }
        return arr.toString()
    }

    private fun parse(raw: String): List<TimerItem> = try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TimerItem(
                id = o.getLong("id"),
                label = o.optString("label", ""),
                endAtMillis = o.getLong("end"),
                totalMillis = o.optLong("total", 0L),
                createdAtMillis = o.optLong("created", 0L),
                pausedRemainingMillis = if (o.has("pausedRem")) o.getLong("pausedRem") else null,
            )
        }.sortedBy { it.endAtMillis }
    } catch (e: Exception) {
        emptyList()
    }
}
