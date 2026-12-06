package uk.jenis.organiser.nativeapp

import android.Manifest
import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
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

private const val CHANNEL = "calendar-chime"
private const val WATCH = 8101
private const val HOUR = 3_600_000L
private val worker = Executors.newSingleThreadExecutor()

private data class Occurrence(val key: String, val title: String, val start: Long)
private data class Alert(val event: Occurrence, val at: Long, val evening: Boolean) {
    val key = "${event.key}:${event.start}:$at"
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
    val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val end = today.plusDays(4).atStartOfDay(zone).toInstant().toEpochMilli()
    val events = mutableListOf<Occurrence>()
    val store = Entries(context.getSharedPreferences("today", Context.MODE_PRIVATE))
    for (entry in store.household()) {
        val time = entry.time ?: continue
        val start = LocalDate.parse(entry.day).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
        if (start in now..end) events += Occurrence(entry.id, entry.title, start)
    }
    if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
        val id = context.selectedCalendarId()
        if (id >= 0) {
            val range = Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(range, now)
            ContentUris.appendId(range, end)
            val columns = arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN)
            val where = "calendar_id=? AND allDay=0 AND eventStatus IS NOT 2 AND selfAttendeeStatus IS NOT 2"
            checkNotNull(context.contentResolver.query(range.build(), columns, where, arrayOf(id.toString()), null)).use {
                while (it.moveToNext()) if (it.getLong(2) > now) {
                    events += Occurrence("cal:$id:${it.getLong(0)}", it.getString(1) ?: "Calendar event", it.getLong(2))
                }
            }
        }
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(WATCH) == null) jobs.schedule(calendarWatch(context))
    }

    val alerts = events.flatMap { event ->
        val day = Instant.ofEpochMilli(event.start).atZone(zone).toLocalDate()
        val evening = day.minusDays(1).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        listOf(Alert(event, evening, true), Alert(event, event.start - HOUR, false))
    }
    // Re-read live occurrences at delivery. A moved or deleted event cannot match its old alarm.
    val pending = prefs.getStringSet("pending", emptySet()).orEmpty()
    for (alert in alerts.filter { it.key in pending && it.at <= now }) {
        val whenText = Instant.ofEpochMilli(alert.event.start).atZone(zone)
            .format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.UK))
        val lead = if (alert.evening) "Tomorrow" else "In one hour"
        postReminder(context, alert.key, alert.event.title, "$lead · $whenText")
    }
    val current = alerts.filter { it.at <= now && it.event.start > now }
        .groupBy { it.event }.values.map { stages -> stages.maxBy { it.at } }
        .sortedBy { it.event.start }
    val dismissed = prefs.getStringSet("dismissed", emptySet()).orEmpty()
        .intersect(current.map { it.key }.toSet())
    val banners = JSONArray()
    for (alert in current.filter { it.key !in dismissed }) {
        banners.put(JSONArray().put(alert.key).put(alert.event.title).put(alert.event.start))
    }
    val future = alerts.filter { it.at > now }
    val next = minOf(current.minOfOrNull { it.event.start } ?: end, future.minOfOrNull { it.at } ?: end, today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    prefs.edit().putString("banners", banners.toString()).putStringSet("dismissed", dismissed).putStringSet("pending", future.mapTo(mutableSetOf()) { it.key }).commit()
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

internal fun postReminder(context: Context, tag: String, title: String, detail: String) {
    val manager = context.getSystemService(NotificationManager::class.java)
    val previous = manager.getNotificationChannel("calendar-reminders")
    // Android fixes a channel's sound on creation. Keep any explicit quiet or custom setting.
    val channelId = if (previous != null && (previous.importance != NotificationManager.IMPORTANCE_HIGH ||
            previous.sound != Settings.System.DEFAULT_NOTIFICATION_URI)) previous.id else CHANNEL
    if (channelId == CHANNEL && manager.getNotificationChannel(CHANNEL) == null) {
        val sound = Uri.parse("android.resource://${context.packageName}/raw/reminder_chime")
        val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val channel = NotificationChannel(CHANNEL, "Calendar reminder chime", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(sound, audio)
        manager.createNotificationChannel(channel)
        if (previous != null) manager.deleteNotificationChannel(previous.id)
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
