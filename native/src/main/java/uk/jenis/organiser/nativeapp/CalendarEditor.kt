package uk.jenis.organiser.nativeapp

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter

internal data class CalendarEvent(val id: Long, val title: String, val start: Long, val end: Long, val allDay: Boolean)

internal data class EventDestination(val id: Long, val name: String, val access: Int)

internal fun Activity.destination(id: Long): EventDestination {
    val uri = ContentUris.withAppendedId(Calendars.CONTENT_URI, id)
    return checkNotNull(contentResolver.query(uri, arrayOf(Calendars.CALENDAR_DISPLAY_NAME, Calendars.CALENDAR_ACCESS_LEVEL), null, null, null)).use {
        check(it.moveToFirst()) { "This calendar is no longer available." }
        EventDestination(id, it.getString(0), it.getInt(1))
    }
}

internal fun Activity.saveEvent(calendar: EventDestination, old: CalendarEvent?, title: String, start: Long, end: Long, allDay: Boolean) {
    val current = destination(calendar.id)
    check(current.access >= Calendars.CAL_ACCESS_CONTRIBUTOR) { "This calendar is read-only." }
    val values = ContentValues().apply {
        put(Events.TITLE, title)
        put(Events.DTSTART, start)
        put(Events.DTEND, end)
    }
    if (old == null) {
        values.put(Events.ALL_DAY, if (allDay) 1 else 0)
        values.put(Events.CALENDAR_ID, calendar.id)
        values.put(Events.EVENT_TIMEZONE, if (allDay) "UTC" else ZoneId.systemDefault().id)
        checkNotNull(contentResolver.insert(Events.CONTENT_URI, values)) { "The calendar couldn’t save this event." }
    } else {
        // Compare the fields shown in the editor before overwriting a concurrently synced change.
        val where = "_id=? AND calendar_id=? AND deleted=0 AND COALESCE(title,'')=? AND dtstart=? AND dtend=? AND allDay=? AND COALESCE(rrule,'')='' AND COALESCE(rdate,'')=''"
        val args = arrayOf(old.id.toString(), calendar.id.toString(), old.title, old.start.toString(), old.end.toString(), if (old.allDay) "1" else "0")
        val changed = contentResolver.update(Events.CONTENT_URI, values, where, args)
        check(changed == 1) { "This event has changed. Close the editor and reopen it to use the latest version." }
    }
}

internal fun Activity.calendarEditor(calendar: EventDestination, old: CalendarEvent?,
    persist: (String, Long, Long, Boolean, (String?) -> Unit) -> Unit) {
    val zone = ZoneId.systemDefault()
    val first = ZonedDateTime.now(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
    var allDay = old?.allDay ?: false
    val displayZone = if (allDay) ZoneOffset.UTC else zone
    var from = old?.let { Instant.ofEpochMilli(it.start).atZone(displayZone) } ?: first
    var until = old?.let { Instant.ofEpochMilli(it.end).atZone(displayZone) } ?: first.plusHours(1)
    val margin = (20 * resources.displayMetrics.density).toInt()
    val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(margin, margin / 2, margin, 0) }
    fun label(text: String) { fields.addView(TextView(this).also { it.text = text }) }
    label("Calendar · ${calendar.name}")
    val title = EditText(this).apply { hint = "Event title"; setSingleLine(); setText(old?.title.orEmpty()) }
    fields.addView(title)
    val daySwitch = CheckBox(this).apply { text = "All day"; isChecked = allDay; isEnabled = old == null }
    fields.addView(daySwitch)
    val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy")
    val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
    val redraw = mutableListOf<() -> Unit>()
    fun setPoint(isStart: Boolean, value: ZonedDateTime) {
        if (isStart) {
            val duration = Duration.between(from, until)
            from = value
            until = from.plus(duration)
        } else until = value
        redraw.forEach { it() }
    }
    for (isStart in listOf(true, false)) {
        label(if (isStart) "Starts" else "Ends")
        val row = LinearLayout(this)
        fields.addView(row)
        fun point() = if (isStart) from else until
        val date = Button(this)
        val time = Button(this)
        row.addView(date); row.addView(time)
        fun visibleDate() = if (allDay && !isStart) point().minusDays(1) else point()
        date.setOnClickListener {
            val p = visibleDate()
            DatePickerDialog(this, { _, y, m, d ->
                val picked = LocalDate.of(y, m + 1, d).plusDays(if (allDay && !isStart) 1 else 0)
                setPoint(isStart, ZonedDateTime.of(picked, point().toLocalTime(), point().zone))
            }, p.year, p.monthValue - 1, p.dayOfMonth).show()
        }
        time.setOnClickListener {
            val p = point()
            TimePickerDialog(this, { _, h, m -> setPoint(isStart, p.withHour(h).withMinute(m).withSecond(0).withNano(0)) },
                p.hour, p.minute, true).show()
        }
        redraw += {
            date.text = visibleDate().format(dateFormat)
            time.text = point().format(timeFormat)
            time.visibility = if (allDay) android.view.View.GONE else android.view.View.VISIBLE
        }
    }
    daySwitch.setOnCheckedChangeListener { _, checked ->
        allDay = checked
        if (checked) {
            from = from.toLocalDate().atStartOfDay(ZoneOffset.UTC)
            until = until.toLocalDate().atStartOfDay(ZoneOffset.UTC).let { if (it <= from) from.plusDays(1) else it }
        } else {
            from = from.toLocalDate().atTime(first.toLocalTime()).atZone(zone)
            until = from.plusHours(1)
        }
        redraw.forEach { it() }
    }
    redraw.forEach { it() }
    val error = TextView(this)
    fields.addView(error)
    val dialog = AlertDialog.Builder(this).setTitle(if (old == null) "New calendar event" else "Edit calendar event")
        .setView(ScrollView(this).apply { addView(fields) }).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
    dialog.setOnShowListener {
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        save.setOnClickListener {
            val name = title.text.toString().trim()
            when {
                name.isEmpty() -> title.error = "Enter an event title"
                until <= from -> error.text = "The end must be after the start."
                else -> {
                    save.isEnabled = false
                    persist(name, from.toInstant().toEpochMilli(), until.toInstant().toEpochMilli(), allDay) { problem ->
                        if (problem == null) dialog.dismiss() else { error.text = problem; save.isEnabled = true }
                    }
                }
            }
        }
    }
    dialog.show()
}
