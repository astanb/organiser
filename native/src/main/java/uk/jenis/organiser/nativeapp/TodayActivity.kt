package uk.jenis.organiser.nativeapp

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val ink = Color(0xff18213c)
private val paper = Color(0xfff3f5fb)
private val card = Color(0xffffffff)
private val line = Color(0xffd9dfec)
private val colours = listOf(Color(0xff55e0aa), Color(0xffff9874), Color(0xff75beff), Color(0xffd6a4ff), Color(0xffffdb61))
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.UK)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEE", Locale.UK)
private val shortDateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

class TodayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(24, 33, 60)
        window.navigationBarColor = window.statusBarColor
        val store = Entries(getSharedPreferences("today", MODE_PRIVATE))
        setContent { Screen(store, this) }
    }
}

@Composable
private fun Label(text: String, size: Int, colour: Color = ink, bold: Boolean = false, done: Boolean = false) {
    BasicText(text, style = TextStyle(color = colour, fontSize = size.sp,
        fontFamily = FontFamily.SansSerif, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None))
}

@Composable
private fun Action(text: String, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.heightIn(min = 44.dp).background(if (selected) ink else Color(0xffe5eafb), shape)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) { Label(text, 17, if (selected) Color.White else ink) }
}

@Composable
private fun Screen(store: Entries, activity: Activity) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) { now = LocalDateTime.now(); delay((60 - now.second) * 1000L) }
    }
    val day = now.toLocalDate()
    var week by rememberSaveable { mutableStateOf(true) }
    val dates = remember(day, week) { List(if (week) 7 else 1) { day.plusDays(it.toLong()) } }
    var example by remember { mutableStateOf(store.example) }
    var items by remember(example, day) { mutableStateOf(store.load(day)) }
    var filter by rememberSaveable { mutableStateOf("") }
    val people = (listOf("Family", "Jeni", "Alex") + items.map { it.person }).distinct()
    val visible = items.filter { filter.isEmpty() || it.person == filter }
    fun update(rows: List<Entry>) { store.save(day, rows); items = rows }
    fun add(event: Boolean) = entryDialog(activity, event, people, filter.ifEmpty { "Family" }) { title, person, time ->
        update(items + Entry(title, person, day.toString(), time))
    }

    var options by rememberSaveable { mutableStateOf(false) }
    fun toggleTask(task: Entry) = update(items.map { if (it.id == task.id) it.copy(done = !it.done) else it })
    Column(Modifier.fillMaxSize().background(paper).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().background(ink).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(if (week) "${day.format(shortDateFormat)} – ${dates.last().format(shortDateFormat)}" else now.format(dateFormat),
                27, Color.White, bold = true)
            Action("Week", selected = week) { week = true }
            Action("Today", selected = !week) { week = false }
            Action("Options", selected = options) { options = !options }
            Label(now.format(clockFormat), 20, Color.White)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (options) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(if (example) "Use my household" else "View example") {
                    store.example = !example; example = store.example; filter = ""
                }
                Action("Open iCloud Calendar") {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.icloud.com/calendar/")))
                }
            }
            val localEvents = visible.filter { it.time != null }
            val tasks = visible.filter { it.time == null }
            val schedule: @Composable (Modifier) -> Unit = { mod ->
                val rows: @Composable (List<Entry>, ((CalendarEvent?) -> Unit)?) -> Unit = { synced, edit ->
                    val events = (localEvents + synced).sortedWith(compareBy({ it.time != "All day" && it.time != "Ongoing" }, { it.time }))
                    val grouped = events.groupBy { it.day }
                    if (week) {
                        WeekGrid(dates, grouped, people, edit) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Label("Tasks", 21, bold = true)
                                Action("+ Task") { add(false) }
                            }
                            tasks.forEach { task ->
                                ItemRow(task, colours[people.indexOf(task.person) % colours.size]) { toggleTask(task) }
                            }
                        }
                    } else {
                        val entries = grouped[day.toString()].orEmpty()
                        if (entries.isEmpty()) Label("No events scheduled for today.", 18)
                        entries.forEach { item ->
                            val event = item.calendarEvent
                            ItemRow(item, colours[people.indexOf(item.person).coerceAtLeast(0) % colours.size],
                                edit = if (event != null && edit != null) ({ edit(event) }) else null)
                        }
                    }
                }
                val calendar: @Composable (List<Entry>, String?, (() -> Unit)?, ((CalendarEvent?) -> Unit)?, (() -> Unit)?) -> Unit =
                    { synced, status, refresh, edit, choose ->
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf("") + people).forEach { person ->
                                Action(person.ifEmpty { "Everyone" }, selected = person == filter) { filter = person }
                            }
                            Action("+ Event") { if (edit != null) edit(null) else add(true) }
                        }
                        if (options) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (choose != null) Action("Choose calendar", onClick = choose)
                            if (refresh != null) Action("Refresh", onClick = refresh)
                            if (edit != null) Action("+ Local event") { add(true) }
                        }
                        if (status != null) Label(status, 15)
                        rows(synced.filter { filter.isEmpty() || it.person == filter }, edit)
                    }
                Column(mod) {
                    if (example) {
                        Label("Example calendar", 15)
                        calendar(emptyList(), null, null, null, null)
                    } else CalendarSchedule(activity, day, dates.size, now) { synced, status, refresh, edit, choose ->
                        calendar(synced, status, refresh, edit, choose)
                    }
                }
            }
            val taskList: @Composable (Modifier) -> Unit = { mod ->
                Panel("Tasks", "+ Task", mod, { add(false) }) {
                    if (tasks.isEmpty()) Label("No tasks on this list.", 18)
                    tasks.forEach { task -> ItemRow(task, colours[people.indexOf(task.person) % colours.size]) {
                        toggleTask(task)
                    } }
                }
            }
            BoxWithConstraints {
                if (week) schedule(Modifier.fillMaxWidth()) else if (maxWidth >= 650.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    schedule(Modifier.weight(1.1f)); taskList(Modifier.weight(1f))
                } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    schedule(Modifier.fillMaxWidth()); taskList(Modifier.fillMaxWidth())
                }
            }

        }
    }
}

@Composable
private fun Panel(title: String, action: String, modifier: Modifier, add: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    Column(modifier.background(card, shape).border(1.dp, line, shape).padding(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Label(title, 32, bold = true); Action(action, onClick = add)
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun WeekGrid(dates: List<LocalDate>, events: Map<String, List<Entry>>, people: List<String>,
                     edit: ((CalendarEvent?) -> Unit)?, todayTasks: @Composable () -> Unit) {
    val gap = 6.dp
    val shape = RoundedCornerShape(8.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val width = ((maxWidth - gap * (dates.size - 1)) / (dates.size + 1)).coerceAtLeast(105.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(gap)) {
            dates.forEach { date ->
                val today = date == dates.first()
                Column(Modifier.width(if (today) width * 2 else width).heightIn(min = 360.dp).fillMaxHeight().background(card, shape).border(1.dp, line, shape)) {
                    Column(Modifier.fillMaxWidth().background(if (today) Color(0xff354cdb) else Color(0xffe5eafb), shape)
                        .padding(10.dp)) {
                        Label(if (today) "Today · ${date.format(weekdayFormat)}" else date.format(weekdayFormat), 22, if (today) Color.White else ink, bold = true)
                        Label(date.format(shortDateFormat), 15, if (today) Color.White else ink)
                    }
                    Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val entries = events[date.toString()].orEmpty()
                        if (today && entries.isEmpty()) Box(Modifier.padding(4.dp)) { Label("No events", 14) }
                        entries.forEach { item ->
                            val event = item.calendarEvent
                            val action = if (event != null && edit != null) {
                                Modifier.clickable(role = Role.Button) { edit(event) }
                            } else Modifier
                            val colour = colours[people.indexOf(item.person).coerceAtLeast(0) % colours.size]
                            Column(Modifier.fillMaxWidth().background(colour, shape)
                                .then(action).padding(8.dp)) {
                                item.time?.let { Label(it, 15) }
                                Label(item.title, if (today) 24 else 18, bold = true)
                                Label(item.person, 14)
                            }
                        }
                        if (today) todayTasks()
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: Entry, colour: Color, edit: (() -> Unit)? = null, toggle: (() -> Unit)? = null) {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(line))
    val action = if (edit != null) Modifier.clickable(role = Role.Button, onClick = edit) else if (toggle == null) Modifier else Modifier.toggleable(item.done, role = Role.Checkbox) { toggle() }
    Row(Modifier.fillMaxWidth().then(action).heightIn(min = 70.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (item.time != null) Box(Modifier.width(76.dp)) { Label(item.time, 21) }
        else Box(Modifier.padding(end = 14.dp).size(24.dp).border(2.dp, ink, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center) { if (item.done) Label("✓", 17) }
        Spacer(Modifier.width(4.dp).height(42.dp).background(colour))
        Column(Modifier.padding(start = 12.dp)) { Label(item.title, 21, done = item.done); Label(item.person, 15) }
    }
}

private fun entryDialog(activity: Activity, event: Boolean, people: List<String>, initialPerson: String,
                        save: (String, String, String?) -> Unit) {
    val pad = (20 * activity.resources.displayMetrics.density).toInt()
    val fields = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
    fun caption(text: String) { fields.addView(TextView(activity).also { it.text = text }) }
    caption("Title")
    val title = EditText(activity).apply { setSingleLine() }
    fields.addView(title)
    caption("Who’s it for?")
    val person = AutoCompleteTextView(activity).apply {
        setSingleLine(); setText(initialPerson)
        setAdapter(ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, people))
        setOnClickListener { showDropDown() }
    }
    fields.addView(person)
    var time = "12:00"
    if (event) {
        caption("Start time today")
        fields.addView(Button(activity).apply {
            text = time
            setOnClickListener {
                TimePickerDialog(activity, { _, hour, minute ->
                    time = String.format(Locale.UK, "%02d:%02d", hour, minute); text = time
                }, time.take(2).toInt(), time.takeLast(2).toInt(), true).show()
            }
        })
    }
    val dialog = AlertDialog.Builder(activity).setTitle(if (event) "Add an event" else "Add a task")
        .setView(ScrollView(activity).apply { addView(fields) }).setNegativeButton("Cancel", null)
        .setPositiveButton("Save", null).create()
    dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val name = title.text.toString().trim()
        val owner = person.text.toString().trim()
        when {
            name.isEmpty() -> title.error = "Enter a title"
            owner.isEmpty() -> person.error = "Enter a name"
            else -> { save(name, owner, if (event) time else null); dialog.dismiss() }
        }
    } }
    dialog.show()
}
