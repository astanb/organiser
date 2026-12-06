package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayLabel = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK)
private val monthLabel = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)
private val timeLabel = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun PlannerDialog(title: String, close: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    PlannerWindow(onDismissRequest = close) { PlannerSheet(title, body) }
}

@Composable
internal fun PlannerSheet(title: String, body: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.widthIn(max = 490.dp).fillMaxWidth().background(paper, RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(title, 27, bold = true)
            Spacer(Modifier.fillMaxWidth().height(2.dp).background(ink))
            body()
        }
}

@Composable
internal fun Field(label: String, value: String, change: (String) -> Unit) {
    Label(label, 15, bold = true)
    BasicTextField(value, change, Modifier.fillMaxWidth().background(card).border(1.dp, line)
        .semantics { contentDescription = label }.padding(12.dp), singleLine = true,
        textStyle = TextStyle(color = ink, fontSize = 20.sp), cursorBrush = SolidColor(ink))
}

@Composable
private fun DateChoice(initial: LocalDate, close: () -> Unit, choose: (LocalDate) -> Unit) {
    var month by rememberSaveable { mutableStateOf(YearMonth.from(initial)) }
    PlannerSheet("Choose date") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Action("‹") { month = month.minusMonths(1) }
            Label(month.format(monthLabel), 20, bold = true)
            Action("›") { month = month.plusMonths(1) }
        }
        Row {
            listOf("M","T","W","T","F","S","S").forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Label(it, 14) } }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
            Row {
                repeat(7) { column ->
                    val n = week * 7 + column - offset + 1
                    if (n in 1..month.lengthOfMonth()) {
                        val date = month.atDay(n)
                        Box(Modifier.weight(1f).height(44.dp)
                            .background(if (date == initial) ink else card, RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) { choose(date) }, contentAlignment = Alignment.Center) {
                            Label(n.toString(), 17, if (date == initial) card else ink)
                        }
                    } else Spacer(Modifier.weight(1f))
                }
            }
        }
        Action("Cancel", onClick = close)
    }
}

@Composable
private fun TimeChoice(initial: LocalTime, close: () -> Unit, choose: (LocalTime) -> Unit) {
    var hour by rememberSaveable { mutableIntStateOf(initial.hour) }
    var minute by rememberSaveable { mutableIntStateOf(initial.minute) }
    PlannerSheet("Choose time") {
        Label(LocalTime.of(hour, minute).format(timeLabel), 32, bold = true)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NumberList("Hour", 24, hour) { hour = it }
            NumberList("Minute", 60, minute) { minute = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Cancel", onClick = close)
            Action("Set time", true) { choose(LocalTime.of(hour, minute)) }
        }
    }
}

@Composable
private fun RowScope.NumberList(label: String, count: Int, selected: Int, choose: (Int) -> Unit) {
    Column(Modifier.weight(1f)) {
        Label(label, 15, bold = true)
        LazyColumn(Modifier.fillMaxWidth().height(148.dp), state = rememberLazyListState(initialFirstVisibleItemIndex = selected)) {
            items(count) { n ->
                Box(Modifier.fillMaxWidth().height(44.dp).background(if (selected == n) ink else card)
                    .clickable(role = Role.Button) { choose(n) }, contentAlignment = Alignment.Center) {
                    Label(n.toString().padStart(2, '0'), 20, if (selected == n) card else ink)
                }
            }
        }
    }
}

@Composable
internal fun LocalEditor(event: Boolean, day: LocalDate, datedTask: Boolean, people: List<String>, initialPerson: String, existing: Entry?, close: () -> Unit, deleteTask: (Entry) -> Unit,
                         save: (String, String, String?, LocalDate?) -> Unit) {
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var person by rememberSaveable { mutableStateOf(existing?.person ?: initialPerson) }
    var time by rememberSaveable { mutableStateOf(LocalTime.NOON) }
    var dated by rememberSaveable { mutableStateOf(datedTask) }
    var date by rememberSaveable { mutableStateOf(day) }
    var picking by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    PlannerWindow(onDismissRequest = { if (picking.isNotEmpty()) picking = "" else close() }) {
        if (picking == "delete" && existing != null) {
            PlannerSheet("Delete task?") {
                Label(existing.title, 22, bold = true)
                Label("${existing.person} · ${existing.taskDate?.format(dayLabel) ?: "To-do list"}", 17, personColour(existing.person).accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("Keep task") { picking = "" }
                    Action("Delete task", true) { deleteTask(existing) }
                }
            }
            return@PlannerWindow
        }
        if (picking == "date") {
            DateChoice(date, { picking = "" }) { date = it; picking = "" }
            return@PlannerWindow
        }
        if (picking == "time") {
            TimeChoice(time, { picking = "" }) { time = it; picking = "" }
            return@PlannerWindow
        }
        PlannerSheet(if (existing != null) "Edit task" else if (event) "New local event" else "New task") {
            Field("Title", title) { title = it }
            Field("Who’s it for?", person) { person = it }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                people.forEach { ColourButton(it, personColour(it), it == person) { person = it } }
            }
            if (!event) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("To-do list", !dated) { dated = false }
                Action("On a date", dated) { dated = true }
            }
            if (event || dated) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(date.format(dayLabel)) { picking = "date" }
                if (event) Action(time.format(timeLabel)) { picking = "time" }
            }
            if (error.isNotEmpty()) Label(error, 16)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existing != null) Action("Delete") { picking = "delete" }
                Action("Cancel", onClick = close)
                Action("Save", true) {
                    when {
                        title.isBlank() -> error = "Enter a title."
                        person.isBlank() -> error = "Enter a name."
                        else -> save(title.trim(), person.trim(), if (event) time.format(timeLabel) else null,
                            date.takeIf { event || dated })
                    }
                }
            }
        }
    }
}

@Composable
internal fun EventEditor(calendar: EventDestination, old: CalendarEvent?, day: LocalDate, close: () -> Unit,
                         delete: (CalendarEvent, (String) -> Unit) -> Unit,
                         save: (String, Long, Long, Boolean, (String) -> Unit) -> Unit) {
    val zone = ZoneId.systemDefault()
    val first = remember(day) {
        val now = ZonedDateTime.now(zone)
        val nextHour = now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
        if (day == now.toLocalDate()) nextHour else day.atTime(nextHour.toLocalTime()).atZone(zone)
    }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var allDay by rememberSaveable { mutableStateOf(old?.allDay ?: false) }
    val displayZone = if (allDay) ZoneOffset.UTC else zone
    var from by rememberSaveable { mutableStateOf(old?.let { Instant.ofEpochMilli(it.start).atZone(displayZone) } ?: first) }
    var until by rememberSaveable { mutableStateOf(old?.let { Instant.ofEpochMilli(it.end).atZone(displayZone) } ?: first.plusHours(1)) }
    var picking by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    fun change(start: Boolean, value: ZonedDateTime) {
        if (start) {
            val duration = Duration.between(from, until)
            from = value
            until = value.plus(duration)
        } else until = value
    }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    PlannerWindow(onDismissRequest = {
        if (!saving) when {
            confirmingDelete -> confirmingDelete = false
            picking.isNotEmpty() -> picking = ""
            else -> close()
        }
    }) {
        if (confirmingDelete && old != null) {
            val originalStart = Instant.ofEpochMilli(old.start).atZone(displayZone)
            PlannerSheet("Delete event?") {
                Label(old.title.ifBlank { "Untitled event" }, 22, bold = true)
                Label(originalStart.format(dayLabel) + " · " +
                    (if (old.allDay) "All day" else originalStart.format(timeLabel)), 18)
                Label("Remove from ${calendar.name} and cancel its reminders?", 16)
                if (error.isNotEmpty()) Label(error, 16)
                if (saving) Label("Deleting…", 17) else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("Keep event") { confirmingDelete = false; error = "" }
                    Action("Delete event", true) {
                        saving = true
                        delete(old) { error = it; saving = false }
                    }
                }
            }
            return@PlannerWindow
        }
        if (picking.isNotEmpty()) {
            val start = picking.startsWith("Starts")
            val point = if (start) from else until
            if (picking.endsWith("Date")) {
                val lastDay = allDay && !start
                val date = if (lastDay) point.toLocalDate().minusDays(1) else point.toLocalDate()
                DateChoice(date, { picking = "" }) {
                    change(start, ZonedDateTime.of(if (lastDay) it.plusDays(1) else it, point.toLocalTime(), point.zone))
                    picking = ""
                }
            } else TimeChoice(point.toLocalTime(), { picking = "" }) {
                change(start, point.with(it))
                picking = ""
            }
            return@PlannerWindow
        }
        PlannerSheet(if (old == null) "New calendar event" else "Edit calendar event") {
            Label("Calendar · ${calendar.name}", 16, personColour(calendar.name).accent)
            Field("Event title", title) { title = it }
            if (old == null) Action(if (allDay) "✓ All day" else "All day", allDay) {
                allDay = !allDay
                if (allDay) {
                    from = from.toLocalDate().atStartOfDay(ZoneOffset.UTC)
                    until = maxOf(from.plusDays(1), until.toLocalDate().atStartOfDay(ZoneOffset.UTC))
                } else {
                    from = from.toLocalDate().atTime(first.toLocalTime()).atZone(zone)
                    until = from.plusHours(1)
                }
            } else if (allDay) Label("All day", 16)
            for (start in listOf(true, false)) {
                val key = if (start) "Starts" else "Ends"
                val point = if (start) from else until
                val date = if (allDay && !start) point.minusDays(1) else point
                Label(key, 15, bold = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(date.format(dayLabel)) { picking = key + "Date" }
                    if (!allDay) Action(point.format(timeLabel)) { picking = key + "Time" }
                }

            }
            if (error.isNotEmpty()) Label(error, 16)
            if (saving) Label("Saving…", 17) else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (old != null) Action("Delete") { error = ""; confirmingDelete = true }
                Action("Cancel", onClick = close)
                Action("Save", true) {
                    when {
                        title.isBlank() -> error = "Enter an event title."
                        until <= from -> error = "The end must be after the start."
                        else -> {
                            saving = true
                            save(title.trim(), from.toInstant().toEpochMilli(), until.toInstant().toEpochMilli(), allDay) {
                                error = it
                                saving = false
                            }
                        }
                    }
                }
            }
        }
    }
}
