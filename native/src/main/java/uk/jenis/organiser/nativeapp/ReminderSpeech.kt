package uk.jenis.organiser.nativeapp

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

private const val chimeMillis = 1500L
private const val gapBetweenMessagesMillis = 6000L

internal data class ReminderRules(
    val eveningBefore: Boolean = true,
    val eveningHour: Int = 18,
    val minutesBefore: Int = 60,
    val tone: Boolean = true,
    val voice: Boolean = true,
    val weekdayQuietUntil: Int = 7,
    val weekendQuietUntil: Int = 9,
    val quietTone: Boolean = false,
    val quietVoice: Boolean = true,
    val webhooks: List<String> = emptyList()
) {
    fun keep(context: Context) = context.getSharedPreferences("reminders", Context.MODE_PRIVATE).edit()
        .putBoolean("eveningBefore", eveningBefore).putInt("eveningHour", eveningHour).putInt("minutesBefore", minutesBefore)
        .putBoolean("tone", tone).putBoolean("spoken", voice)
        .putInt("weekdayQuietUntil", weekdayQuietUntil).putInt("weekendQuietUntil", weekendQuietUntil)
        .putBoolean("quietTone", quietTone).putBoolean("quietVoice", quietVoice)
        .putString("webhooks", JSONArray(webhooks).toString()).apply()

    companion object {
        fun load(context: Context): ReminderRules {
            val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
            val standard = ReminderRules()
            val saved = JSONArray(prefs.getString("webhooks", "[]"))
            return ReminderRules(prefs.getBoolean("eveningBefore", standard.eveningBefore), prefs.getInt("eveningHour", standard.eveningHour),
                prefs.getInt("minutesBefore", standard.minutesBefore), prefs.getBoolean("tone", standard.tone),
                prefs.getBoolean("spoken", standard.voice), prefs.getInt("weekdayQuietUntil", standard.weekdayQuietUntil),
                prefs.getInt("weekendQuietUntil", standard.weekendQuietUntil), prefs.getBoolean("quietTone", standard.quietTone),
                prefs.getBoolean("quietVoice", standard.quietVoice), List(saved.length()) { saved.getString(it) })
        }
    }
}

internal data class Delivery(val at: Long, val notice: Boolean, val tone: Boolean, val message: Boolean)

internal fun quietEnd(time: Long, zone: ZoneId, rules: ReminderRules): Long {
    val local = Instant.ofEpochMilli(time).atZone(zone)
    val weekend = local.dayOfWeek == DayOfWeek.SATURDAY || local.dayOfWeek == DayOfWeek.SUNDAY
    val opening = if (weekend) rules.weekendQuietUntil else rules.weekdayQuietUntil
    return if (local.hour < opening) local.toLocalDate().atTime(opening, 0).atZone(zone).toInstant().toEpochMilli() else time
}

internal fun deliveries(alertAt: Long, start: Long, zone: ZoneId, rules: ReminderRules): List<Delivery> {
    val opens = quietEnd(alertAt, zone, rules)
    val quiet = opens != alertAt
    val heldTone = quiet && rules.quietTone && rules.tone
    val heldMessage = quiet && rules.quietVoice
    val first = Delivery(alertAt, true, rules.tone && !heldTone, !heldMessage)
    val later = Delivery(opens, heldTone, heldTone, heldMessage)
    return if ((heldTone || heldMessage) && opens < start) listOf(first, later) else listOf(first)
}

internal fun leadText(minutes: Long): String = when {
    minutes >= 60 && minutes % 60 == 0L -> if (minutes == 60L) "In one hour" else "In ${minutes / 60} hours"
    else -> "In ${minutes.coerceAtLeast(1)} min"
}

internal fun spokenReminder(announcement: String, start: Long, spokenAt: Long, zone: ZoneId): String {
    val begins = Instant.ofEpochMilli(start).atZone(zone)
    val said = Instant.ofEpochMilli(spokenAt).atZone(zone).toLocalDate()
    val day = when (begins.toLocalDate()) {
        said -> "today"
        said.plusDays(1) -> "tomorrow"
        else -> "on ${begins.format(DateTimeFormatter.ofPattern("EEEE", Locale.UK))}"
    }
    val clock = begins.format(DateTimeFormatter.ofPattern(if (begins.minute == 0) "h a" else "h:mm a", Locale.UK)).lowercase(Locale.UK)
    return "Reminder. $announcement, $day at $clock."
}

internal fun reminderPayload(message: String, title: String, person: String, start: Long, stage: String, sent: Long, zone: ZoneId): String {
    fun stamp(time: Long) = Instant.ofEpochMilli(time).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    return JSONObject().put("source", "family-organiser").put("version", 1).put("type", "reminder")
        .put("stage", stage).put("message", message).put("title", title).put("person", person)
        .put("start", stamp(start)).put("sent", stamp(sent)).toString()
}

internal fun isWebhookAddress(text: String) =
    (text.startsWith("http://") || text.startsWith("https://")) && runCatching { URL(text).host.isNotEmpty() }.getOrDefault(false)

internal fun postToWebhook(address: String, body: String): Boolean = runCatching {
    val connection = URL(address).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 4000
        connection.readTimeout = 8000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray()) }
        connection.responseCode in 200..299
    } finally { connection.disconnect() }
}.onFailure { Log.w("OrganiserReminders", "Webhook ${URL(address).host} did not answer", it) }.getOrDefault(false)

internal object ReminderOutput {
    private val speech = Executors.newSingleThreadExecutor()
    private val webhooks = Executors.newSingleThreadExecutor()
    private var voice: ReadBack? = null

    @Synchronized
    fun prepare(context: Context): ReadBack = voice ?: ReadBack(context.applicationContext).also { voice = it }

    fun say(context: Context, words: String, afterChime: Boolean) {
        val reader = prepare(context)
        Presence.noticed()
        speech.execute {
            if (afterChime) Thread.sleep(chimeMillis)
            reader.say(words)
        }
    }

    fun send(addresses: List<String>, body: String) {
        if (addresses.isEmpty()) return
        webhooks.execute {
            val received = addresses.count { postToWebhook(it, body) }
            Log.i("OrganiserReminders", "Webhooks: $received of ${addresses.size} received the reminder")
            Thread.sleep(gapBetweenMessagesMillis)
        }
    }
}
