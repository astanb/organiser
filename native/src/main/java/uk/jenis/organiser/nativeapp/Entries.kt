package uk.jenis.organiser.nativeapp

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal data class Entry(
    val title: String,
    val person: String,
    val day: String,
    val time: String? = null, // Tasks have no scheduled start time.
    val done: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
    val calendarEvent: CalendarEvent? = null,
    val taskDate: LocalDate? = null,
    val endsAt: Long? = null
) {
    fun isOver(now: java.time.LocalDateTime): Boolean {
        if (endsAt != null) return endsAt <= now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val date = LocalDate.parse(day)
        val start = time?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() } ?: return date < now.toLocalDate()
        return date.atTime(start).plusHours(1) <= now
    }
}

internal class Entries(private val prefs: SharedPreferences) {
    var example: Boolean
        get() = prefs.getBoolean("example", true)
        set(value) { prefs.edit().putBoolean("example", value).apply() }

    private fun key(day: LocalDate) = if (example) "example.$day" else "household"

    fun load(day: LocalDate): List<Entry> {
        return read(key(day), day)
    }

    fun household(): List<Entry> = read("household", null)

    private fun read(key: String, day: LocalDate?): List<Entry> {
        val saved = prefs.getString(key, null)
        if (saved == null) {
            if (day == null || key == "household") return emptyList()
            val date = day.toString()
            val first = householdPeople.getOrElse(1) { everyone }
            val second = householdPeople.getOrElse(2) { first }
            return listOf(
                Entry("Weekly food shop", everyone, date, "09:00"),
                Entry("Swimming", first, date, "15:30"),
                Entry("Dinner together", everyone, date, "18:00"),
                Entry("Plan meals for the week", first, date),
                Entry("Put the bins out", second, date),
                Entry("Write the shopping list", everyone, date)
            ).map { it.copy(id = "example:$date:${it.title}") }
        }
        val array = JSONArray(saved)
        return List(array.length()) { index ->
            val row = array.getJSONObject(index)
            Entry(row.getString("title"), currentName(row.getString("person")), row.getString("day"),
                if (row.has("time")) row.getString("time") else null, row.getBoolean("done"), row.getString("id"),
                taskDate = if (row.isNull("taskDate")) null else LocalDate.parse(row.getString("taskDate")))
        }
    }

    fun save(day: LocalDate, items: List<Entry>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(JSONObject().put("title", item.title).put("person", item.person)
                .put("taskDate", item.taskDate?.toString()).put("day", item.day).put("time", item.time).put("done", item.done).put("id", item.id))
        }
        prefs.edit().putString(key(day), array.toString()).apply()
    }
}
