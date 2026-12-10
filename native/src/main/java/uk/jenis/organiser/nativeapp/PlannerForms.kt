package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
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
    val shape = RoundedCornerShape(26.dp)
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().background(card, shape).border(1.dp, line, shape)
        .verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(title, 25, bold = true)
        body()
    }
}

@Composable
internal fun Field(label: String, value: String, plain: Boolean = false, change: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caption(label)
        BasicTextField(value, change, Modifier.fillMaxWidth().background(paper, rowShape)
            .border(if (focused) 2.dp else 1.dp, if (focused) ink else line, rowShape)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label }.padding(horizontal = 14.dp, vertical = 13.dp), singleLine = true,
            keyboardOptions = if (plain) KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password) else KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            textStyle = TextStyle(color = ink, fontSize = 20.sp), cursorBrush = SolidColor(ink))
    }
}

@Composable
private fun DateChoice(initial: LocalDate, close: () -> Unit, choose: (LocalDate) -> Unit) {
    var month by rememberSaveable { mutableStateOf(YearMonth.from(initial)) }
    PlannerSheet("Choose date") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconAction(Glyph.PREVIOUS, "Previous month") { month = month.minusMonths(1) }
            Label(month.format(monthLabel), 20, bold = true)
            IconAction(Glyph.NEXT, "Next month") { month = month.plusMonths(1) }
        }
        Row {
            listOf("M","T","W","T","F","S","S").forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Caption(it) } }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
            Row {
                repeat(7) { column ->
                    val n = week * 7 + column - offset + 1
                    if (n in 1..month.lengthOfMonth()) {
                        val date = month.atDay(n)
                        Box(Modifier.weight(1f).height(48.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(if (date == initial) ink else card)
                                .clickable(role = Role.Button) { choose(date) }, contentAlignment = Alignment.Center) {
                                Label(n.toString(), 17, if (date == initial) card else ink, bold = date == initial)
                            }
                        }
                    } else Spacer(Modifier.weight(1f))
                }
            }
        }
        ButtonRow { Action("Cancel", onClick = close) }
    }
}

@Composable
private fun TimeChoice(initial: LocalTime, close: () -> Unit, choose: (LocalTime) -> Unit) {
    var hour by rememberSaveable { mutableIntStateOf(initial.hour) }
    var minute by rememberSaveable { mutableIntStateOf(initial.minute) }
    PlannerSheet("Choose time") {
        Label(LocalTime.of(hour, minute).format(timeLabel), 36, bold = true)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NumberList("Hour", 24, hour) { hour = it }
            NumberList("Minute", 60, minute) { minute = it }
        }
        ButtonRow {
            Action("Cancel", onClick = close)
            Action("Set time", true) { choose(LocalTime.of(hour, minute)) }
        }
    }
}

@Composable
private fun RowScope.NumberList(label: String, count: Int, selected: Int, choose: (Int) -> Unit) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caption(label)
        LazyColumn(Modifier.fillMaxWidth().height(184.dp).clip(rowShape).background(paper), state = rememberLazyListState(initialFirstVisibleItemIndex = selected)) {
            items(count) { n ->
                Box(Modifier.fillMaxWidth().height(46.dp).background(if (selected == n) ink else paper)
                    .clickable(role = Role.Button) { choose(n) }, contentAlignment = Alignment.Center) {
                    Label(n.toString().padStart(2, '0'), 20, if (selected == n) card else ink, bold = selected == n)
                }
            }
        }
    }
}

@Composable
internal fun LocalEditor(event: Boolean, day: LocalDate, people: List<String>, initialPerson: String, existing: Entry?,
                         close: () -> Unit, delete: (Entry) -> Unit, save: (String, String, String?, LocalDate?) -> Unit) {
    val kind = if (event) "event" else "to-do"
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var person by rememberSaveable { mutableStateOf(existing?.person ?: initialPerson) }
    var allDay by rememberSaveable { mutableStateOf(existing != null && existing.time == null) }
    var time by rememberSaveable { mutableStateOf(existing?.time?.let { LocalTime.parse(it) } ?: LocalTime.NOON) }
    var date by rememberSaveable { mutableStateOf(day) }
    var picking by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    PlannerWindow(onDismissRequest = { if (picking.isNotEmpty()) picking = "" else close() }) {
        if (picking == "delete" && existing != null) {
            PlannerSheet("Delete $kind?") {
                Label(existing.title, 22, bold = true)
                Label(existing.person + if (event) " · ${date.format(dayLabel)}" else "", 17, personColour(existing.person).accent)
                ButtonRow {
                    Action("Keep $kind") { picking = "" }
                    DangerAction("Delete $kind", true) { delete(existing) }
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
        PlannerSheet(if (existing != null) "Edit $kind" else "New $kind") {
            if (event) Label("Kept on this tablet only", 16, muted)
            Field("Title", title) { title = it }
            Field("Who’s it for?", person) { person = it }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { ColourButton(it, personColour(it), it == person) { person = it } }
            }
            if (event) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(date.format(dayLabel)) { picking = "date" }
                if (!allDay) Action(time.format(timeLabel)) { picking = "time" }
                Action(if (allDay) "✓ All day" else "All day", allDay) { allDay = !allDay }
            }
            if (error.isNotEmpty()) Label(error, 16, danger)
            ButtonRow {
                if (existing != null) {
                    DangerAction("Delete") { picking = "delete" }
                    Spacer(Modifier.weight(1f))
                }
                Action("Cancel", onClick = close)
                Action("Save", true) {
                    when {
                        title.isBlank() -> error = "Enter a title."
                        person.isBlank() -> error = "Enter a name."
                        else -> save(title.trim(), person.trim(), time.format(timeLabel).takeIf { event && !allDay },
                            date.takeIf { event })
                    }
                }
            }
        }
    }
}

@Composable
internal fun EventEditor(calendarFor: (String) -> LinkedCalendar?, owner: String, old: CalendarEvent?, day: LocalDate, people: List<String>, close: () -> Unit,
                         delete: (CalendarEvent, (String) -> Unit) -> Unit,
                         save: (String, String, Long, Long, Boolean, String, (String) -> Unit) -> Unit) {
    val zone = ZoneId.systemDefault()
    val first = remember(day) {
        val now = ZonedDateTime.now(zone)
        val nextHour = now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
        if (day == now.toLocalDate()) nextHour else day.atTime(nextHour.toLocalTime()).atZone(zone)
    }
    val original = remember(old) { ownedTitle(old?.title.orEmpty(), people, owner) }
    var title by rememberSaveable { mutableStateOf(original.title) }
    var person by rememberSaveable { mutableStateOf(original.person) }
    val calendarName = calendarFor(person)?.name ?: "none linked"
    var allDay by rememberSaveable { mutableStateOf(old?.allDay ?: false) }
    val displayZone = if (allDay) ZoneOffset.UTC else zone
    var from by rememberSaveable { mutableStateOf(old?.let { Instant.ofEpochMilli(it.start).atZone(displayZone) } ?: first) }
    var until by rememberSaveable { mutableStateOf(old?.let { Instant.ofEpochMilli(it.end).atZone(displayZone) } ?: first.plusHours(1)) }
    val series = remember(old) { old?.takeIf { it.rule.isNotEmpty() }?.let { recurrence(it.rule, from.toLocalDate(), zone) } }
    var repeat by rememberSaveable { mutableStateOf(series?.repeat ?: Repeat.NEVER) }
    var lastDay by rememberSaveable { mutableStateOf(series?.lastDay) }
    var choosingRepeat by remember { mutableStateOf(false) }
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
                Label(original.title.ifBlank { "Untitled event" }, 22, bold = true)
                Label(originalStart.format(dayLabel) + " · " +
                    (if (old.allDay) "All day" else originalStart.format(timeLabel)), 18)
                Label(if (old.rule.isEmpty()) "Remove from $calendarName and cancel its reminders?"
                      else "This repeats. Remove every occurrence from $calendarName and cancel their reminders?", 16)
                if (error.isNotEmpty()) Label(error, 16, danger)
                if (saving) Label("Deleting…", 17, muted) else ButtonRow {
                    Action("Keep event") { confirmingDelete = false; error = "" }
                    DangerAction("Delete event", true) {
                        saving = true
                        delete(old) { error = it; saving = false }
                    }
                }
            }
            return@PlannerWindow
        }
        if (picking == "Until") {
            DateChoice(lastDay ?: from.toLocalDate().plusMonths(3), { picking = "" }) { lastDay = it; picking = "" }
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
        PlannerSheet(if (old == null) "New event" else if (old.rule.isEmpty()) "Edit event" else "Edit repeating event") {
            Label("Calendar · $calendarName", 16, muted)
            Field("Title", title) { title = it }
            Caption("Who’s it for?")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { ColourButton(it, personColour(it), it == person) { person = it } }
            }
            if (old == null) Action(if (allDay) "✓ All day" else "All day", allDay) {
                allDay = !allDay
                if (allDay) {
                    from = from.toLocalDate().atStartOfDay(ZoneOffset.UTC)
                    until = maxOf(from.plusDays(1), until.toLocalDate().atStartOfDay(ZoneOffset.UTC))
                } else {
                    from = from.toLocalDate().atTime(first.toLocalTime()).atZone(zone)
                    until = from.plusHours(1)
                }
            } else if (allDay) Label("All day", 16, muted)
            for (start in listOf(true, false)) {
                val key = if (start) "Starts" else "Ends"
                val point = if (start) from else until
                val date = if (allDay && !start) point.minusDays(1) else point
                Caption(key)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(date.format(dayLabel)) { picking = key + "Date" }
                    if (!allDay) Action(point.format(timeLabel)) { picking = key + "Time" }
                }

            }
            Caption("Repeats")
            Dropdown(Repeat.entries.map { it.label }, repeat.ordinal, choosingRepeat, { choosingRepeat = !choosingRepeat }) {
                repeat = Repeat.entries[it]
                choosingRepeat = false
            }
            if (repeat != Repeat.NEVER) {
                Caption("Until")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(lastDay?.format(dayLabel) ?: "No end date", lastDay != null) { picking = "Until" }
                    if (lastDay != null) Action("Clear end date") { lastDay = null }
                }
                if (old != null) Label("Changes apply to every occurrence, starting from the first.", 16, muted)
            }
            if (error.isNotEmpty()) Label(error, 16, danger)
            if (saving) Label("Saving…", 17, muted) else ButtonRow {
                if (old != null) {
                    DangerAction("Delete") { error = ""; confirmingDelete = true }
                    Spacer(Modifier.weight(1f))
                }
                Action("Cancel", onClick = close)
                Action("Save", true) {
                    when {
                        title.isBlank() -> error = "Enter an event title."
                        until <= from -> error = "The end must be after the start."
                        repeat != Repeat.NEVER && lastDay?.isBefore(from.toLocalDate()) == true -> error = "The last day must be on or after the start."
                        else -> {
                            saving = true
                            val rule = recurrenceRule(Recurrence(repeat, lastDay), allDay, zone)
                            save(person, title.trim(), from.toInstant().toEpochMilli(), until.toInstant().toEpochMilli(), allDay, rule) {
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
