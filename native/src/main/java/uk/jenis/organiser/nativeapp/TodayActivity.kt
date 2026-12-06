package uk.jenis.organiser.nativeapp

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

internal val ink = Color(0xff233c31)
internal val paper = Color(0xfffaf6eb)
internal val card = Color(0xfffffaf0)
internal val line = Color(0xffdad6c8)
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.UK)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEE", Locale.UK)
private val shortDateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val taskDateFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

class TodayActivity : ComponentActivity() {
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.hidePlannerBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.hidePlannerBars()
        val store = Entries(getSharedPreferences("today", MODE_PRIVATE))
        refreshReminders(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            PersonTheme(getSharedPreferences("personColours", MODE_PRIVATE)) { choose -> Screen(store, this, choose) }
        }
    }
}

@Composable
internal fun Label(text: String, size: Int, colour: Color = ink, bold: Boolean = false, done: Boolean = false) {
    BasicText(text, style = TextStyle(color = colour, fontSize = size.sp,
        fontFamily = FontFamily.SansSerif, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None))
}

@Composable
internal fun Action(text: String, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.heightIn(min = 44.dp).background(if (selected) ink else Color(0xffede8da), shape)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) { Label(text, 17, if (selected) Color.White else ink) }
}

@Composable
private fun Screen(store: Entries, activity: Activity, chooseColour: (String, PersonColour) -> Unit) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) { now = LocalDateTime.now(); delay((60 - now.second) * 1000L) }
    }
    val day = now.toLocalDate()
    var view by rememberSaveable { mutableStateOf("Week") }
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val month = YearMonth.from(day).plusMonths(monthOffset.toLong())
    val firstDay = when (view) {
        "Month" -> month.atDay(1)
        "Week", "Meals" -> day.plusWeeks(weekOffset.toLong())
        else -> selectedDay ?: day
    }
    val days = when (view) {
        "Month" -> month.lengthOfMonth()
        "Week", "Meals" -> 7
        else -> 1
    }
    val dates = remember(firstDay, days) { List(days) { firstDay.plusDays(it.toLong()) } }
    val defaultDate = if (day in dates) day else firstDay
    var example by remember { mutableStateOf(store.example) }
    var items by remember(example, day) { mutableStateOf(store.load(day)) }
    var filter by rememberSaveable { mutableStateOf("") }
    val people = (householdPeople + items.map { it.person }).distinct()
    val visible = items.filter { filter.isEmpty() || it.person == filter }
    fun update(rows: List<Entry>) { store.save(day, rows); items = rows; refreshReminders(activity) }
    var localForm by rememberSaveable(example, day.takeIf { example }) { mutableStateOf<Boolean?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var formDay by rememberSaveable { mutableStateOf(day) }
    var datedTask by rememberSaveable { mutableStateOf(false) }
    var showTodos by rememberSaveable { mutableStateOf(false) }
    var formPerson by rememberSaveable { mutableStateOf("Family") }
    fun add(event: Boolean, date: LocalDate = defaultDate, dated: Boolean = false, person: String = filter.ifEmpty { "Family" }) {
        formPerson = person
        editingId = null
        showTodos = false
        formDay = date
        datedTask = dated
        localForm = event
    }
    fun editTask(task: Entry) {
        editingId = task.id
        formDay = task.taskDate ?: defaultDate
        datedTask = task.taskDate != null
        localForm = false
    }
    localForm?.let { event ->
        val existing = items.find { it.id == editingId }
        if (editingId == null || existing != null) LocalEditor(event, formDay, datedTask, people,
            formPerson, existing, { localForm = null }, deleteTask = { task ->
                update(items.filterNot { it.id == task.id })
                localForm = null
            }) { title, person, time, date ->
            if (existing == null) {
                update(items + Entry(title, person, (date ?: day).toString(), time, taskDate = date.takeUnless { event }))
            } else {
                update(items.map { item ->
                    if (item.id == existing.id) item.copy(title = title, person = person,
                        day = date?.toString() ?: item.day, taskDate = date) else item
                })
            }
            localForm = null
        }
    }

    var previewStart by rememberSaveable { mutableLongStateOf(0L) }
    var choosingSound by rememberSaveable { mutableStateOf(false) }
    if (choosingSound) ReminderSoundPicker(activity) { choosingSound = false }
    var pickingColours by rememberSaveable { mutableStateOf(false) }
    if (pickingColours) ColourPicker(people, chooseColour) { pickingColours = false }
    var options by rememberSaveable { mutableStateOf(false) }
    fun toggleTask(task: Entry) = update(items.map { if (it.id == task.id) it.copy(done = !it.done) else it })
    Column(Modifier.fillMaxSize().background(paper).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Action("Today", selected = view == "Day" && firstDay == day) {
                    view = "Day"; selectedDay = null; weekOffset = 0; monthOffset = 0
                }
                Action("Week", selected = view == "Week") { view = "Week" }
                Action("Month", selected = view == "Month") { view = "Month" }
                Action("Tasks", selected = view == "Tasks") { view = "Tasks" }
                Action("Shopping", selected = view == "Shopping") { view = "Shopping" }
                Action("Meals", selected = view == "Meals") { view = "Meals" }
            }
            Action("Options", selected = options) { options = !options }
            Label(now.format(clockFormat), 22, ink, bold = true)
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(line))
        Row(Modifier.fillMaxWidth().background(card).horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val heading = when (view) {
                "Tasks" -> "Family tasks"
                "Shopping" -> "Shopping list"
                "Week", "Meals" -> "${firstDay.format(shortDateFormat)} – ${dates.last().format(shortDateFormat)}"
                "Month" -> month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK))
                else -> firstDay.format(dateFormat)
            }
            Label(heading, 24, ink, bold = true)
            if (view == "Week" || view == "Meals") {
                Action("Previous week") { weekOffset-- }
                Action("Next week") { weekOffset++ }
                if (weekOffset != 0) Action("Back to this week") { weekOffset = 0 }
            } else if (view == "Month") {
                Action("Previous month") { monthOffset-- }
                Action("Next month") { monthOffset++ }
                if (monthOffset != 0) Action("Back to this month") { monthOffset = 0 }
            }
        }
        Spacer(Modifier.fillMaxWidth().height(2.dp).background(ink))
        ReminderPanel(activity, now, previewStart) { previewStart = 0L }
        val pageScroll = if (view == "Week" || view == "Meals") Modifier else Modifier.verticalScroll(rememberScrollState())
        Column(Modifier.then(pageScroll).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (options) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(if (example) "Use my household" else "View example") {
                    store.example = !example; example = store.example; filter = ""
                }
                Action("Family colours") { pickingColours = true }
                Action("Reminder sound") { choosingSound = true }
                Action("Test reminder") {
                    previewStart = System.currentTimeMillis() + 3_600_000L
                    postReminder(activity, "sound-test", "Calendar reminder", "Reminder sound test")
                }
                Action("Open iCloud Calendar") {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.icloud.com/calendar/")))
                }
            }
            if (view == "Day" && firstDay == day) WeatherPanel(activity, day)
            val localEvents = visible.filter { it.time != null }
            val tasks = visible.filter { it.time == null }
            val todos = tasks.filter { it.taskDate == null }
            val datedTasks = tasks.filter { it.taskDate != null }.groupBy { it.taskDate }
            val taskRow: @Composable (Entry) -> Unit = { task ->
                ItemRow(task, edit = { editTask(task) }) { toggleTask(task) }
            }
            if (view == "Meals") {
                if (example) Label("Example household", 15)
                val prefs = activity.getSharedPreferences(if (example) "exampleMeals" else "householdMeals", Activity.MODE_PRIVATE)
                key(example, firstDay) { MealPlanner(dates, day, prefs) }
                return@Column
            }
            if (view == "Shopping") {
                key(example) { ShoppingList(activity.getSharedPreferences("shopping", Activity.MODE_PRIVATE), example) }
                return@Column
            }
            if (view == "Tasks") {
                if (example) Label("Example household", 15)
                TaskBoard(items.filter { it.time == null }, { person -> add(false, day, person = person) },
                    ::editTask, ::toggleTask)
                return@Column
            }
            val todoRows: @Composable () -> Unit = {
                if (todos.isEmpty()) Label("No tasks on this list.", 18)
                todos.forEach { taskRow(it) }
            }
            if (showTodos && localForm == null) PlannerDialog("To-do list", { showTodos = false }) {
                todoRows()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("+ Task") { add(false) }
                    Action("Close") { showTodos = false }
                }
            }
            val schedule: @Composable (Modifier) -> Unit = { mod ->
                val rows: @Composable (List<Entry>, ((CalendarEvent?) -> Unit)?) -> Unit = { synced, edit ->
                    val events = (localEvents + synced).sortedWith(compareBy({ it.time != "All day" && it.time != "Ongoing" }, { it.time }))
                    val grouped = events.groupBy { it.day }
                    if (view == "Month") {
                        MonthGrid(dates, day, grouped, datedTasks) { date ->
                            selectedDay = date
                            view = "Day"
                        }
                    } else if (view == "Week") {
                        WeekGrid(dates, day, grouped, edit) { date ->
                            datedTasks[date].orEmpty().forEach { taskRow(it) }
                            if (date == day && todos.isNotEmpty()) {
                                Label("To-do list", 21, bold = true)
                                todoRows()
                            }
                        }
                    } else {
                        val entries = grouped[firstDay.toString()].orEmpty()
                        if (entries.isEmpty()) Label("No events scheduled.", 18)
                        entries.forEach { item ->
                            val event = item.calendarEvent
                            ItemRow(item,
                                edit = if (event != null && edit != null) ({ edit(event) }) else null)
                        }
                        datedTasks[firstDay].orEmpty().forEach { taskRow(it) }
                    }
                }
                val calendar: @Composable (List<Entry>, String?, (() -> Unit)?, ((CalendarEvent?) -> Unit)?, (() -> Unit)?) -> Unit =
                    { synced, status, refresh, edit, choose ->
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf("") + people).forEach { person ->
                                if (person.isEmpty()) Action("Everyone", filter.isEmpty()) { filter = "" }
                                else ColourButton(person, personColour(person), person == filter) { filter = person }
                            }
                            Action("+ Task") { add(false, dated = true) }
                            if (view != "Day") Action("To-do list") { showTodos = true }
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
                    } else CalendarSchedule(activity, firstDay, dates.size, now, defaultDate) { synced, status, refresh, edit, choose ->
                        calendar(synced, status, refresh, edit, choose)
                    }
                }
            }
            val taskList: @Composable (Modifier) -> Unit = { mod ->
                Panel("To-do list", "+ Task", mod, { add(false) }) { todoRows() }
            }
            BoxWithConstraints {
                if (view != "Day") schedule(Modifier.fillMaxWidth()) else if (maxWidth >= 650.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
private fun WeekGrid(dates: List<LocalDate>, currentDay: LocalDate, events: Map<String, List<Entry>>,
                     edit: ((CalendarEvent?) -> Unit)?, dayTasks: @Composable (LocalDate) -> Unit) {
    val gap = 2.dp
    val shape = RoundedCornerShape(8.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val units = if (currentDay in dates) dates.size + 1 else dates.size
        val width = ((maxWidth - gap * (dates.size - 1)) / units).coerceAtLeast(105.dp)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                dates.forEach { date ->
                    val today = date == currentDay
                    Column(Modifier.width(if (today) width * 2 else width).padding(10.dp)) {
                        Label(if (today) "TODAY · ${date.format(weekdayFormat).uppercase(Locale.UK)}" else date.format(weekdayFormat).uppercase(Locale.UK), 14, bold = true)
                        Label(date.dayOfMonth.toString(), 31, if (today) Color(0xff914227) else ink, bold = true)
                    }
                }
            }
            key(dates.first()) {
                Row(Modifier.verticalScroll(rememberScrollState()).height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                    dates.forEach { date ->
                        val today = date == currentDay
                        Column(Modifier.width(if (today) width * 2 else width).heightIn(min = 360.dp).fillMaxHeight().drawBehind {
                            drawLine(line, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx())
                        }) {
                            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val entries = events[date.toString()].orEmpty()
                                if (today && entries.isEmpty()) Box(Modifier.padding(4.dp)) { Label("No events", 14) }
                                entries.forEach { item ->
                                    val event = item.calendarEvent
                                    val action = if (event != null && edit != null) {
                                        Modifier.clickable(role = Role.Button) { edit(event) }
                                    } else Modifier
                                    val colour = personColour(item.person)
                                    Column(Modifier.fillMaxWidth().background(colour.tint, shape)
                                        .drawBehind { drawLine(colour.accent, Offset(2.dp.toPx(), 3.dp.toPx()), Offset(2.dp.toPx(), size.height - 3.dp.toPx()), 3.dp.toPx()) }
                                        .then(action).padding(horizontal = 11.dp, vertical = 8.dp)) {
                                        item.time?.let { Label(it, 15) }
                                        Label(item.title, if (today) 24 else 18, bold = true)
                                        Label(item.person, 14)
                                    }
                                }
                                dayTasks(date)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: Entry, edit: (() -> Unit)? = null, toggle: (() -> Unit)? = null) {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(line))
    val action = if (edit == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Edit ${item.title}", onClick = edit)
    val colour = personColour(item.person)
    Row(Modifier.fillMaxWidth().background(colour.tint).then(action).heightIn(min = 70.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (item.time != null) Box(Modifier.width(76.dp)) { Label(item.time, 21) }
        else if (toggle != null) TaskCheckbox(item, toggle)
        Spacer(Modifier.width(4.dp).height(42.dp).background(colour.accent))
        Column(Modifier.padding(start = 12.dp)) { Label(item.title, 21, done = item.done); Label(item.person, 15) }
    }
}

@Composable
private fun TaskCheckbox(item: Entry, toggle: () -> Unit) {
    Box(Modifier.size(48.dp)
        .toggleable(item.done, role = Role.Checkbox) { toggle() }
        .semantics { contentDescription = "Complete ${item.title}" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).border(2.dp, ink, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
            if (item.done) Label("✓", 17)
        }
    }
}

@Composable
private fun TaskBoard(tasks: List<Entry>, add: (String) -> Unit,
                      edit: (Entry) -> Unit, toggle: (Entry) -> Unit) {
    val owners = (householdPeople.drop(1) + "Family" + tasks.map { it.person }).distinct()
    val byPerson = tasks.sortedWith(compareBy<Entry> { it.taskDate == null }.thenBy { it.taskDate }.thenBy { it.done })
        .groupBy { it.person }
    val gap = 6.dp
    val shape = RoundedCornerShape(10.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        val columns = ((maxWidth + gap) / (156.dp + gap)).toInt().coerceIn(1, 5)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            owners.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    group.forEach { person ->
                        val colour = personColour(person)
                        Column(Modifier.weight(1f).fillMaxHeight().background(colour.tint, shape).padding(5.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Label(person, 22, bold = true)
                                Action("+ Task") { add(person) }
                            }
                            byPerson[person].orEmpty().forEach { task ->
                                Row(Modifier.fillMaxWidth().background(card, shape).border(1.dp, line, shape)
                                    .clickable(role = Role.Button, onClickLabel = "Edit ${task.title}") { edit(task) }
                                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TaskCheckbox(task) { toggle(task) }
                                    Column(Modifier.padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Label(task.title, 19, bold = true, done = task.done)
                                        Label(task.taskDate?.format(taskDateFormat) ?: "To-do list", 15)
                                    }
                                }
                            }
                        }
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
