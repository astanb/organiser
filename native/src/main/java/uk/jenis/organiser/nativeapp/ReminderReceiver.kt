package uk.jenis.organiser.nativeapp

import android.Manifest
import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.provider.Settings
import android.os.Build
import android.provider.CalendarContract
import android.provider.CalendarContract.Instances
import android.util.Log
import org.json.JSONArray
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

private const val WATCH = 8101
private val worker = Executors.newSingleThreadExecutor()

private data class Occurrence(val key: String, val title: String, val start: Long, val person: String) {
    val announcement = if (person == everyone) title else "$person: $title"
}
private data class Alert(val event: Occurrence, val at: Long, val evening: Boolean) {
    val key = "${event.key}:${event.start}:$at"
}
private data class Due(val alert: Alert, val delivery: Delivery) {
    val key = "${alert.key}:${delivery.at}"
}

internal fun refreshReminders(context: Context, finished: () -> Unit = {}) {
    val app = context.applicationContext
    worker.execute {
        try {
            schedule(app)
        } catch (failure: RuntimeException) {
            Log.e("OrganiserReminders", "Unable to schedule calendar reminders", failure)
            arm(app, System.currentTimeMillis() + 60_000)
        } finally {
            finished()
        }
    }
}

private fun arm(context: Context, time: Long) {
    val alarm = context.getSystemService(AlarmManager::class.java)
    val intent = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
        alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
    } else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
}

private fun schedule(context: Context) {
    Household.load(context)
    val rules = ReminderRules.load(context)
    if (rules.voice) ReminderOutput.prepare(context)
    val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val end = today.plusDays(4).atStartOfDay(zone).toInstant().toEpochMilli()
    val events = mutableListOf<Occurrence>()
    val store = Entries(context.getSharedPreferences("today", Context.MODE_PRIVATE))
    val household = store.household()
    val people = (householdPeople + household.map { it.person }).distinct()
    for (entry in household) {
        val time = entry.time ?: continue
        val start = LocalDate.parse(entry.day).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
        if (start in now..end) events += Occurrence(entry.id, entry.title, start, entry.person)
    }
    if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
        for (calendar in context.linkedCalendars()) {
            val id = calendar.id
            val range = Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(range, now)
            ContentUris.appendId(range, end)
            val columns = arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN)
            val where = "calendar_id=? AND allDay=0 AND eventStatus IS NOT 2 AND selfAttendeeStatus IS NOT 2"
            checkNotNull(context.contentResolver.query(range.build(), columns, where, arrayOf(id.toString()), null)).use {
                while (it.moveToNext()) if (it.getLong(2) > now) {
                    val owned = ownedTitle(it.getString(1) ?: "Calendar event", people, calendar.owner)
                    events += Occurrence("cal:$id:${it.getLong(0)}", owned.title, it.getLong(2), owned.person)
                }
            }
        }
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(WATCH) == null) jobs.schedule(calendarWatch(context))
    }

    val alerts = events.flatMap { event ->
        val day = Instant.ofEpochMilli(event.start).atZone(zone).toLocalDate()
        val evening = day.minusDays(1).atTime(rules.eveningHour, 0).atZone(zone).toInstant().toEpochMilli()
        listOfNotNull(Alert(event, evening, true).takeIf { rules.eveningBefore },
            Alert(event, event.start - rules.minutesBefore * 60_000L, false).takeIf { rules.minutesBefore > 0 })
    }
    // Re-read live occurrences at delivery. A moved or deleted event cannot match its old alarm.
    val due = alerts.flatMap { alert -> deliveries(alert.at, alert.event.start, zone, rules).map { Due(alert, it) } }
    val pending = prefs.getStringSet("pending", emptySet()).orEmpty()
    for (item in due.filter { it.key in pending && it.delivery.at <= now && it.alert.event.start > now }.sortedBy { it.alert.event.start }) {
        val event = item.alert.event
        if (item.delivery.notice) {
            val whenText = Instant.ofEpochMilli(event.start).atZone(zone)
                .format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.UK))
            val lead = if (item.alert.evening) "Tomorrow" else leadText((event.start - now + 59_999) / 60_000)
            postReminder(context, item.alert.key, event.announcement, "$lead · $whenText", item.delivery.tone)
        }
        if (item.delivery.message) {
            val message = spokenReminder(event.announcement, event.start, now, zone)
            if (rules.voice) ReminderOutput.say(context, message, item.delivery.tone)
            ReminderOutput.send(rules.webhooks, reminderPayload(message, event.title, event.person, event.start,
                if (item.alert.evening) "evening_before" else "before_event", now, zone))
        }
    }
    val current = alerts.filter { it.at <= now && it.event.start > now }
        .groupBy { it.event }.values.map { stages -> stages.maxBy { it.at } }
        .sortedBy { it.event.start }
    val dismissed = prefs.getStringSet("dismissed", emptySet()).orEmpty()
        .intersect(current.map { it.key }.toSet())
    val banners = JSONArray()
    for (alert in current.filter { it.key !in dismissed }) {
        banners.put(JSONArray().put(alert.key).put(alert.event.title).put(alert.event.start).put(alert.event.person))
    }
    val future = due.filter { it.delivery.at > now }
    val next = minOf(current.minOfOrNull { it.event.start } ?: end, future.minOfOrNull { it.delivery.at } ?: end, today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    prefs.edit().putString("banners", banners.toString()).putStringSet("dismissed", dismissed).putStringSet("pending", future.mapTo(mutableSetOf()) { it.key }).remove("unspoken").commit()
    arm(context, next)
}

internal fun acknowledgeReminder(context: Context, key: String) {
    val app = context.applicationContext
    worker.execute {
        val prefs = app.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        prefs.edit().putStringSet("dismissed", prefs.getStringSet("dismissed", emptySet()).orEmpty() + key).apply()
        app.getSystemService(NotificationManager::class.java).cancel(key, 1)
    }
}

internal fun postReminder(context: Context, tag: String, title: String, detail: String, audible: Boolean = true) {
    Presence.noticed()
    val manager = context.getSystemService(NotificationManager::class.java)
    val previous = manager.getNotificationChannel("calendar-reminders")
    // Android fixes a channel's sound on creation. Keep any explicit quiet or custom setting.
    val chosen = ReminderSound.chosen(context)
    val sound = chosen ?: ReminderSound.CHIME
    val legacyOverride = previous != null && (previous.importance != NotificationManager.IMPORTANCE_HIGH ||
            previous.sound != Settings.System.DEFAULT_NOTIFICATION_URI)
    val channelId = if (!audible) "calendar-silent" else if (chosen == null && legacyOverride) "calendar-reminders" else sound.channel
    if (manager.getNotificationChannel(channelId) == null) {
        val name = if (audible) "Calendar reminders · ${sound.label}" else "Calendar reminders · Silent"
        val channel = NotificationChannel(channelId, name, NotificationManager.IMPORTANCE_HIGH)
        if (audible) channel.setSound(sound.uri(context), reminderAudio) else channel.setSound(null, null)
        manager.createNotificationChannel(channel)
        if (audible && previous != null && !legacyOverride) manager.deleteNotificationChannel(previous.id)
    }
    val open = PendingIntent.getActivity(context, 0, Intent(context, TodayActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notice = Notification.Builder(context, channelId).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle(title).setContentText(detail).setContentIntent(open)
        .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).build()
    manager.notify(tag, 1, notice)
}

private fun calendarWatch(context: Context): JobInfo =
    JobInfo.Builder(WATCH, ComponentName(context, CalendarWatchService::class.java))
        .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
        .setTriggerContentUpdateDelay(1000).setTriggerContentMaxDelay(5000).build()

class CalendarWatchService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        // Content-triggered jobs are one-shot. Register the successor before reading the provider.
        getSystemService(JobScheduler::class.java).schedule(calendarWatch(this))
        refreshReminders(this) { jobFinished(params, false) }
        return true
    }
    override fun onStopJob(params: JobParameters) = true
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        refreshReminders(context) { result.finish() }
    }
}
