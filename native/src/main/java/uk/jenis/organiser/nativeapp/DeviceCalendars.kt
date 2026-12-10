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

private data class CalendarOption(val id: Long, val name: String, val account: String, val type: String, val providerName: String, val access: Int)

internal data class LinkedCalendar(val id: Long, val owner: String, val name: String, val access: Int) {
    val destination get() = EventDestination(id, name, access)
}

internal fun List<LinkedCalendar>.calendarFor(person: String) =
    find { it.owner == person } ?: find { it.owner == everyone } ?: firstOrNull()

private fun Context.visibleCalendars(): List<CalendarOption> {
    val columns = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.NAME, Calendars.CALENDAR_ACCESS_LEVEL)
    return checkNotNull(contentResolver.query(Calendars.CONTENT_URI, columns, "visible=1", null, Calendars.CALENDAR_DISPLAY_NAME)).use {
        buildList { while (it.moveToNext()) add(CalendarOption(it.getLong(0), it.getString(1).orEmpty(), it.getString(2).orEmpty(), it.getString(3).orEmpty(), it.getString(4).orEmpty(), it.getInt(5))) }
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

private fun calendarLinks(prefs: android.content.SharedPreferences): Map<String, List<String>> {
    prefs.getString("links", null)?.let { saved ->
        val owners = org.json.JSONObject(saved)
        return owners.keys().asSequence().associate { owner ->
            val identities = owners.getJSONArray(owner)
            currentName(owner) to List(identities.length()) { identities.getString(it) }
        }
    }
    val personal = org.json.JSONObject(prefs.getString("personal", null) ?: "{}")
    val earlier = personal.keys().asSequence().associateWith { listOf(personal.getString(it)) }
    val shared = prefs.getString("identity", null) ?: return earlier
    return earlier + (everyone to listOf(shared))
}

private fun keepCalendarLinks(prefs: android.content.SharedPreferences, links: Map<String, List<String>>) {
    val owners = org.json.JSONObject()
    links.filterValues { it.isNotEmpty() }.forEach { (owner, identities) -> owners.put(owner, org.json.JSONArray(identities)) }
    prefs.edit().putString("links", owners.toString()).apply()
}

internal fun Context.linkedCalendars(): List<LinkedCalendar> {
    val prefs = getSharedPreferences("calendar", Context.MODE_PRIVATE)
    if (!prefs.contains("links")) selectedCalendarId()
    val links = calendarLinks(prefs)
    if (links.values.all { it.isEmpty() }) return emptyList()
    val calendars = visibleCalendars()
    return (listOf(everyone) + Household.people).flatMap { owner ->
        links[owner].orEmpty().mapNotNull { identity ->
            calendars.singleOrNull { it.identity() == identity }?.let { LinkedCalendar(it.id, owner, it.name, it.access) }
        }
    }.distinctBy { it.id }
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

private fun Activity.eventsForRange(calendars: List<LinkedCalendar>, day: LocalDate, days: Int, people: List<String>): List<Entry> {
    val owners = calendars.associate { it.id to it.owner }
    val zone = ZoneId.systemDefault()
    val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = day.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    val utc = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val utcEnd = day.plusDays(days.toLong()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val uri = Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(uri, minOf(start, utc))
    ContentUris.appendId(uri, maxOf(end, utcEnd))
    val cols = arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.CALENDAR_DISPLAY_NAME, Instances.EVENT_ID, Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID, Instances.DTEND, Instances.IS_ORGANIZER, Instances.GUESTS_CAN_MODIFY, Instances.CALENDAR_ID,
        Instances.DTSTART, Instances.DURATION, Instances.EXDATE)
    val chosen = "calendar_id IN (${owners.keys.joinToString(",")})"
    return checkNotNull(contentResolver.query(uri.build(), cols, chosen, null, Instances.BEGIN)).use {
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
                val rule = it.getString(6).orEmpty()
                val changeable = it.getString(7).isNullOrEmpty() && it.isNull(8) && (it.getInt(10) != 0 || it.getInt(11) != 0 || it.isNull(10))
                val event = when {
                    !changeable -> null
                    rule.isEmpty() -> if (it.isNull(9)) null
                        else CalendarEvent(it.getLong(5), it.getString(0).orEmpty(), begin, it.getLong(9), allDay, it.getLong(12))
                    else -> {
                        val first = it.getLong(13)
                        val length = durationMillis(it.getString(14).orEmpty())
                        val firstDay = Instant.ofEpochMilli(first).atZone(eventZone).toLocalDate()
                        if (length == null || !it.getString(15).isNullOrEmpty() || recurrence(rule, firstDay, zone) == null) null
                        else CalendarEvent(it.getLong(5), it.getString(0).orEmpty(), first, first + length, allDay, it.getLong(12), rule)
                    }
                }
                val owned = ownedTitle(it.getString(0) ?: "Untitled event", people, owners.getValue(it.getLong(12)))
                while (date <= last) {
                    val time = when {
                        allDay -> "All day"
                        date > beginsAt.toLocalDate() -> "Ongoing"
                        else -> beginsAt.format(DateTimeFormatter.ofPattern("HH:mm"))
                    }
                    val ends = if (allDay) Instant.ofEpochMilli(finish).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
                               else finish
                    add(Entry(owned.title, owned.person, date.toString(),
                        time, id = "calendar:${it.getLong(5)}:$begin:$date", calendarEvent = event, endsAt = ends))
                    date = date.plusDays(1)
                }
            }
        }
    }
}

@Composable
internal fun CalendarSchedule(activity: Activity, day: LocalDate, days: Int, minute: LocalDateTime, defaultDate: LocalDate, people: List<String>, content: @Composable (List<Entry>, String?, (() -> Unit)?, ((CalendarEvent?) -> Unit)?, () -> Unit) -> Unit) {
    val prefs = remember { activity.getSharedPreferences("calendar", Context.MODE_PRIVATE) }
    var linked by remember { mutableStateOf(emptyList<LinkedCalendar>()) }
    var connected by remember { mutableStateOf(prefs.getLong("id", -1) >= 0 || calendarLinks(prefs).values.any { it.isNotEmpty() }) }
    var events by remember(day, days) { mutableStateOf(emptyList<Entry>()) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<List<CalendarOption>?>(null) }
    var choosingFor by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var choosingTarget by remember { mutableStateOf(false) }
    choices?.let { options ->
        val owner = choosingFor
        if (owner == null) PlannerDialog("Calendars", { choices = null }) {
            Label("Link calendars to each person. Their events show in their colour and new events for them are saved there. " +
                "Anything else goes in the $everyone calendar.", 16, muted)
            (listOf(everyone) + Household.people).forEach { who ->
                val theirs = linked.filter { it.owner == who }
                ColourButton("$who · ${theirs.joinToString { it.name }.ifEmpty { "Not linked" }}", personColour(who), theirs.isNotEmpty()) {
                    choosingTarget = false
                    choosingFor = who
                }
            }
            ButtonRow { Action("Done", true) { choices = null } }
        } else PlannerDialog("Calendars for $owner", { choosingFor = null }) {
            val links = remember(revision) { calendarLinks(prefs) }
            val mine = links[owner].orEmpty()
            val taken = links.filterKeys { it != owner }.values.flatten().toSet()
            fun keep(identities: List<String>) {
                keepCalendarLinks(prefs, calendarLinks(prefs) + (owner to identities))
                revision++
                refreshReminders(activity)
                message = null
            }
            Label("Tick every calendar that belongs to $owner.", 16, muted)
            options.filter { it.identity() !in taken }.forEach { option ->
                val identity = option.identity()
                val ticked = identity in mine
                ColourButton((if (ticked) "✓ " else "") + "${option.name} · ${option.account}", personColour(owner), ticked) {
                    keep(if (ticked) mine - identity else mine + identity)
                }
            }
            val writable = mine.mapNotNull { identity -> options.find { it.identity() == identity } }
            if (writable.size > 1) {
                Caption("New events go to")
                Dropdown(writable.map { it.name }, 0, choosingTarget, { choosingTarget = !choosingTarget }) { index ->
                    val first = writable[index].identity()
                    keep(listOf(first) + (mine - first))
                    choosingTarget = false
                }
            }
            ButtonRow { Action("Back", true) { choosingFor = null } }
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
                choosingFor = null
                choices = options
            } catch (e: CancellationException) { throw e }
            catch (e: RuntimeException) { message = "Couldn’t read calendars on this tablet." }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) choose() else message = "Allow calendar access in app settings to show synced events."
    }
    DisposableEffect(connected) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { revision++ }
        }
        val allowed = activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (allowed) activity.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        onDispose { if (allowed) activity.contentResolver.unregisterContentObserver(observer) }
    }
    val linkedIds = linked.map { it.id }
    suspend fun sync(ids: List<Long>, manual: Boolean) {
        try {
            withContext(Dispatchers.IO) { ids.forEach { activity.requestCalendarSync(it, manual) } }
            if (manual) message = "Calendar refresh requested"
        } catch (e: CancellationException) { throw e }
        catch (e: RuntimeException) { message = "Couldn’t request a calendar sync. Check your calendar account." }
    }
    LaunchedEffect(linkedIds) {
        if (linkedIds.isNotEmpty()) (activity as LifecycleOwner).repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                sync(linkedIds, false)
                delay(5 * 60_000L)
            }
        }
    }
    LaunchedEffect(day, days, minute, revision, people) {
        try {
            if (activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
            val resolved = withContext(Dispatchers.IO) { activity.linkedCalendars() }
            linked = resolved
            connected = resolved.isNotEmpty()
            events = if (resolved.isEmpty()) emptyList()
                     else withContext(Dispatchers.IO) { activity.eventsForRange(resolved, day, days, people) }
        } catch (e: CancellationException) { throw e }
        catch (e: RuntimeException) { events = emptyList(); message = "Calendar unavailable. Check the linked calendars in Options." }
    }
    var pending by remember { mutableStateOf<CalendarEvent?>(null) }
    var editing by remember { mutableStateOf(false) }
    var edited by remember { mutableStateOf<CalendarEvent?>(null) }
    fun openEditor(event: CalendarEvent?) {
        val holder = event?.let { original -> linked.find { it.id == original.calendarId } }
        when {
            event != null && holder == null -> message = "Calendar unavailable. Check the linked calendars in Options."
            holder != null && holder.access < Calendars.CAL_ACCESS_CONTRIBUTOR -> message = "This calendar is read-only."
            event != null && event.rule.isNotEmpty() -> scope.launch {
                try {
                    if (withContext(Dispatchers.IO) { activity.hasChangedOccurrences(event) })
                        message = "Some occurrences of this repeating event were changed separately. Edit it on a phone."
                    else { edited = event; editing = true }
                } catch (e: CancellationException) { throw e }
                catch (e: RuntimeException) { message = "Calendar unavailable. Check the linked calendars in Options." }
            }
            else -> { edited = event; editing = true }
        }
    }
    if (editing) {
        val event = edited
        val holder = event?.let { original -> linked.find { it.id == original.calendarId } }
        fun calendarFor(person: String) = holder ?: linked.calendarFor(person)
        fun modify(target: LinkedCalendar, onError: (String) -> Unit, change: () -> Unit) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { change() }
                    editing = false
                    revision++
                    refreshReminders(activity)
                    sync(listOf(target.id), true)
                } catch (e: CancellationException) { throw e }
                catch (e: RuntimeException) {
                    onError(if (e is IllegalStateException) e.message ?: "Calendar unavailable." else "Couldn’t change this calendar.")
                }
            }
        }
        EventEditor(::calendarFor, holder?.owner ?: everyone, event, defaultDate, people, { editing = false }, delete = { original, onError ->
            val target = holder
            if (target == null) onError("Calendar unavailable.") else modify(target, onError) {
                activity.deleteEvent(target.destination, original)
                val manager = activity.getSystemService(android.app.NotificationManager::class.java)
                val prefix = "cal:${target.id}:${original.id}:" + if (original.rule.isEmpty()) "${original.start}:" else ""
                manager.activeNotifications.filter { it.tag?.startsWith(prefix) == true }
                    .forEach { manager.cancel(it.tag, it.id) }
            }
        }) { person, title, start, end, allDay, rule, onError ->
            val target = calendarFor(person)
            if (target == null) onError("Link a calendar in Options first.") else modify(target, onError) {
                activity.saveEvent(target.destination, event, titleInCalendar(person, title, target.owner), start, end, allDay, rule)
            }
        }
    }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openEditor(pending) else message = "Allow calendar editing in app settings to save changes."
    }
    val edit: ((CalendarEvent?) -> Unit)? = if (!connected) null else ({ event ->
        if (activity.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED) openEditor(event)
        else { pending = event; writePermission.launch(Manifest.permission.WRITE_CALENDAR) }
    })
    val refresh: (() -> Unit)? = if (!connected) null else ({ scope.launch { sync(linkedIds, true) }; Unit })
    content(events, message, refresh, edit) {
        if (activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) choose()
        else permission.launch(Manifest.permission.READ_CALENDAR)
    }
}
