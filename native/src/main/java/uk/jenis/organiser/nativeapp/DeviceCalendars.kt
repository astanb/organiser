package uk.jenis.organiser.nativeapp

import android.Manifest
import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Instances
import android.accounts.Account
import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CalendarOption(val id: Long, val name: String, val account: String, val type: String, val providerName: String)

private fun Context.visibleCalendars(): List<CalendarOption> {
    val columns = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.NAME)
    return checkNotNull(contentResolver.query(Calendars.CONTENT_URI, columns, "visible=1", null, Calendars.CALENDAR_DISPLAY_NAME)).use {
        buildList { while (it.moveToNext()) add(CalendarOption(it.getLong(0), it.getString(1).orEmpty(), it.getString(2).orEmpty(), it.getString(3).orEmpty(), it.getString(4).orEmpty())) }
    }
}

private fun CalendarOption.identity() = org.json.JSONArray(listOf(account, type, providerName.ifEmpty { name })).toString()

internal fun Context.selectedCalendarId(): Long {
    val prefs = getSharedPreferences("calendar", Context.MODE_PRIVATE)
    val identity = prefs.getString("identity", null)
    val previous = prefs.getLong("id", -1)
    if (previous < 0 && identity == null) return -1
    val calendars = visibleCalendars()
    val selected = if (identity != null) calendars.singleOrNull { it.identity() == identity }
                   else calendars.find { it.id == previous }
    if (selected == null) return -1
    if (identity == null || selected.id != previous)
        prefs.edit().putLong("id", selected.id).putString("identity", selected.identity()).apply()
    return selected.id
}

private fun Activity.requestCalendarSync(id: Long, manual: Boolean) {
    val uri = ContentUris.withAppendedId(Calendars.CONTENT_URI, id)
    val columns = arrayOf(Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE)
    contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return
        val type = cursor.getString(1)
        if (type == CalendarContract.ACCOUNT_TYPE_LOCAL) return
        val extras = Bundle()
        if (manual) {
            extras.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            extras.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        ContentResolver.requestSync(Account(cursor.getString(0), type), CalendarContract.AUTHORITY, extras)
    }
}

private fun Activity.eventsForRange(id: Long, day: LocalDate, days: Int, people: List<String>): List<Entry> {
    val zone = ZoneId.systemDefault()
    val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = day.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    val utc = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val utcEnd = day.plusDays(days.toLong()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val uri = Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(uri, minOf(start, utc))
    ContentUris.appendId(uri, maxOf(end, utcEnd))
    val cols = arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.CALENDAR_DISPLAY_NAME, Instances.EVENT_ID, Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID, Instances.DTEND, Instances.IS_ORGANIZER, Instances.GUESTS_CAN_MODIFY)
    return checkNotNull(contentResolver.query(uri.build(), cols, "calendar_id=?", arrayOf(id.toString()), Instances.BEGIN)).use {
        buildList {
            while (it.moveToNext()) {
                val begin = it.getLong(1)
                val finish = maxOf(it.getLong(2), begin + 1)
                val allDay = it.getInt(3) != 0
                val eventZone = if (allDay) ZoneOffset.UTC else zone
                val beginsAt = Instant.ofEpochMilli(begin).atZone(eventZone)
                // Android instance end times are exclusive, including for all-day events.
                var date = maxOf(day, beginsAt.toLocalDate())
                val last = minOf(day.plusDays(days.toLong() - 1), Instant.ofEpochMilli(finish - 1).atZone(eventZone).toLocalDate())
                val event = if (it.getString(6).isNullOrEmpty() && it.getString(7).isNullOrEmpty()
                    && it.isNull(8) && !it.isNull(9) && (it.getInt(10) != 0 || it.getInt(11) != 0 || it.isNull(10)))
                    CalendarEvent(it.getLong(5), it.getString(0).orEmpty(), begin, it.getLong(9), allDay) else null
                val owned = ownedTitle(it.getString(0) ?: "Untitled event", people)
                while (date <= last) {
                    val time = when {
                        allDay -> "All day"
                        date > beginsAt.toLocalDate() -> "Ongoing"
                        else -> beginsAt.format(DateTimeFormatter.ofPattern("HH:mm"))
                    }
                    add(Entry(owned.title, owned.person, date.toString(),
                        time, id = "calendar:${it.getLong(5)}:$begin:$date", calendarEvent = event))
                    date = date.plusDays(1)
                }
            }
        }
    }
}

@Composable
internal fun CalendarSchedule(activity: Activity, day: LocalDate, days: Int, minute: LocalDateTime, defaultDate: LocalDate, people: List<String>, content: @Composable (List<Entry>, String?, (() -> Unit)?, ((CalendarEvent?) -> Unit)?, () -> Unit) -> Unit) {
    val prefs = remember { activity.getSharedPreferences("calendar", Context.MODE_PRIVATE) }
    var selected by remember { mutableLongStateOf(prefs.getLong("id", -1)) }
    var events by remember(day, days, selected) { mutableStateOf(emptyList<Entry>()) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<List<CalendarOption>?>(null) }
    choices?.let { options ->
        PlannerDialog("Choose calendar", { choices = null }) {
            fun select(id: Long) {
                selected = id
                prefs.edit().putLong("id", id).putString("identity", options.find { it.id == id }?.identity()).apply()
                refreshReminders(activity)
                message = null
                choices = null
            }
            options.forEach { ColourButton("${it.name} · ${it.account}", personColour(it.name), selected == it.id) { select(it.id) } }
            Action("Local events only", selected < 0) { select(-1) }
            ButtonRow { Action("Cancel") { choices = null } }
        }
    }
    fun choose() {
        scope.launch {
            try {
                val options = withContext(Dispatchers.IO) { activity.visibleCalendars() }
                if (options.isEmpty()) {
                    message = "No synced calendars on this tablet. Connect your calendar account and try again."
                    return@launch
                }
                choices = options
            } catch (e: CancellationException) { throw e }
            catch (e: RuntimeException) { message = "Couldn’t read calendars on this tablet." }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) choose() else message = "Allow calendar access in app settings to show synced events."
    }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(selected) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { revision++ }
        }
        val allowed = activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (allowed) activity.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        onDispose { if (allowed) activity.contentResolver.unregisterContentObserver(observer) }
    }
    suspend fun sync(id: Long, manual: Boolean) {
        try {
            withContext(Dispatchers.IO) { activity.requestCalendarSync(id, manual) }
            if (manual) message = "Calendar refresh requested"
        } catch (e: CancellationException) { throw e }
        catch (e: RuntimeException) { message = "Couldn’t request a calendar sync. Check your calendar account." }
    }
    LaunchedEffect(selected) {
        if (selected >= 0) (activity as LifecycleOwner).repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                sync(selected, false)
                delay(5 * 60_000L)
            }
        }
    }
    LaunchedEffect(day, days, minute, selected, revision, people) {
        try {
            if (activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
            val resolved = withContext(Dispatchers.IO) { activity.selectedCalendarId() }
            if (resolved != selected) { selected = resolved; return@LaunchedEffect }
            if (resolved < 0) return@LaunchedEffect
            events = withContext(Dispatchers.IO) { activity.eventsForRange(selected, day, days, people) }
        } catch (e: CancellationException) { throw e }
        catch (e: RuntimeException) { events = emptyList(); message = "Calendar unavailable. Choose a calendar to reconnect." }
    }
    var pending by remember { mutableStateOf<CalendarEvent?>(null) }
    var editor by remember { mutableStateOf<Pair<EventDestination, CalendarEvent?>?>(null) }
    fun openEditor(event: CalendarEvent?) {
        val id = selected
        scope.launch {
            try {
                val target = withContext(Dispatchers.IO) { activity.destination(id) }
                if (target.access < Calendars.CAL_ACCESS_CONTRIBUTOR) {
                    message = "This calendar is read-only."
                    return@launch
                }
                editor = target to event
            } catch (e: CancellationException) { throw e }
            catch (e: RuntimeException) { message = "Calendar unavailable. Choose a calendar to reconnect." }
        }
    }
    editor?.let { (target, event) ->
        fun modify(onError: (String) -> Unit, change: () -> Unit) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { change() }
                    editor = null
                    revision++
                    refreshReminders(activity)
                    sync(target.id, true)
                } catch (e: CancellationException) { throw e }
                catch (e: RuntimeException) {
                    onError(if (e is IllegalStateException) e.message ?: "Calendar unavailable." else "Couldn’t change this calendar.")
                }
            }
        }
        EventEditor(target, event, defaultDate, people, { editor = null }, delete = { original, onError ->
            modify(onError) {
                activity.deleteEvent(target, original)
                val manager = activity.getSystemService(android.app.NotificationManager::class.java)
                val prefix = "cal:${target.id}:${original.id}:${original.start}:"
                manager.activeNotifications.filter { it.tag?.startsWith(prefix) == true }
                    .forEach { manager.cancel(it.tag, it.id) }
            }
        }) { title, start, end, allDay, onError ->
            modify(onError) { activity.saveEvent(target, event, title, start, end, allDay) }
        }
    }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openEditor(pending) else message = "Allow calendar editing in app settings to save changes."
    }
    val edit: ((CalendarEvent?) -> Unit)? = if (selected < 0) null else ({ event ->
        if (activity.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED) openEditor(event)
        else { pending = event; writePermission.launch(Manifest.permission.WRITE_CALENDAR) }
    })
    val refresh: (() -> Unit)? = if (selected < 0) null else ({ scope.launch { sync(selected, true) }; Unit })
    content(events, message, refresh, edit) {
        if (activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) choose()
        else permission.launch(Manifest.permission.READ_CALENDAR)
    }
}
