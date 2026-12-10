package uk.jenis.organiser.nativeapp

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import java.time.*

internal data class CalendarEvent(val id: Long, val title: String, val start: Long, val end: Long, val allDay: Boolean, val calendarId: Long, val rule: String = "")

internal data class EventDestination(val id: Long, val name: String, val access: Int)

internal fun Activity.destination(id: Long): EventDestination {
    val uri = ContentUris.withAppendedId(Calendars.CONTENT_URI, id)
    return checkNotNull(contentResolver.query(uri, arrayOf(Calendars.CALENDAR_DISPLAY_NAME, Calendars.CALENDAR_ACCESS_LEVEL), null, null, null)).use {
        check(it.moveToFirst()) { "This calendar is no longer available." }
        EventDestination(id, it.getString(0), it.getInt(1))
    }
}

internal fun Activity.addToSyncedCalendar(person: String, plainTitle: String, date: LocalDate, time: LocalTime?, repeat: Repeat): Boolean {
    val allowed = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    if (!allowed) return false
    val linked = linkedCalendars().calendarFor(person) ?: return false
    if (linked.access < Calendars.CAL_ACCESS_CONTRIBUTOR) return false
    val target = linked.destination
    val title = titleInCalendar(person, plainTitle, linked.owner)
    val start = if (time == null) date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        else date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    saveEvent(target, null, title, start, start + if (time == null) 86_400_000L else 3_600_000L, time == null, repeat.rule)
    return true
}

internal fun Activity.hasChangedOccurrences(event: CalendarEvent): Boolean =
    checkNotNull(contentResolver.query(Events.CONTENT_URI, arrayOf(Events._ID), "original_id=? AND deleted=0", arrayOf(event.id.toString()), null))
        .use { it.count > 0 }

internal fun Activity.saveEvent(calendar: EventDestination, old: CalendarEvent?, title: String, start: Long, end: Long, allDay: Boolean, rule: String = "") {
    val current = destination(calendar.id)
    check(current.access >= Calendars.CAL_ACCESS_CONTRIBUTOR) { "This calendar is read-only." }
    val values = ContentValues().apply {
        put(Events.TITLE, title)
        put(Events.DTSTART, start)
        if (rule.isEmpty()) {
            put(Events.DTEND, end)
            putNull(Events.DURATION)
            putNull(Events.RRULE)
        } else {
            putNull(Events.DTEND)
            put(Events.DURATION, eventDuration(end - start, allDay))
            put(Events.RRULE, rule)
        }
    }
    if (old == null) {
        values.put(Events.ALL_DAY, if (allDay) 1 else 0)
        values.put(Events.CALENDAR_ID, calendar.id)
        values.put(Events.EVENT_TIMEZONE, if (allDay) "UTC" else ZoneId.systemDefault().id)
        checkNotNull(contentResolver.insert(Events.CONTENT_URI, values)) { "The calendar couldn’t save this event." }
    } else {
        val changed = contentResolver.update(Events.CONTENT_URI, values, unchangedEvent, old.matchArgs(calendar))
        check(changed == 1) { "This event has changed. Close the editor and reopen it to use the latest version." }
    }
}

// Match the original snapshot so a sync between opening and confirming cannot change the target.
private const val unchangedEvent = "_id=? AND calendar_id=? AND deleted=0 AND COALESCE(title,'')=? AND dtstart=? AND (dtend=? OR COALESCE(rrule,'')<>'') AND allDay=? AND COALESCE(rrule,'')=? AND COALESCE(rdate,'')='' AND COALESCE(exdate,'')='' AND original_id IS NULL"

private fun CalendarEvent.matchArgs(calendar: EventDestination) = arrayOf(
    id.toString(), calendar.id.toString(), title, start.toString(), end.toString(), if (allDay) "1" else "0", rule
)

internal fun Activity.deleteEvent(calendar: EventDestination, event: CalendarEvent) {
    check(linkedCalendars().any { it.id == calendar.id }) { "The linked calendars have changed. Reopen the event." }
    check(destination(calendar.id).access >= Calendars.CAL_ACCESS_CONTRIBUTOR) { "This calendar is read-only." }
    val removed = contentResolver.delete(Events.CONTENT_URI, unchangedEvent, event.matchArgs(calendar))
    check(removed == 1) { "The event was changed or removed. Close the editor and check the calendar." }
}
