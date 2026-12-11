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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlinx.coroutines.delay

private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.UK)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEE", Locale.UK)
private val shortDateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)
private val tabNames = listOf("Day", "Week", "Month", "To-do", "Shopping", "Meals")

class TodayActivity : ComponentActivity() {
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.hidePlannerBars()
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        Presence.noticed()
        return super.dispatchTouchEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.hidePlannerBars()
        Household.load(this)
        Presence.load(this)
        Themes.load(this)
        val store = Entries(getSharedPreferences("today", MODE_PRIVATE))
        refreshReminders(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            Box(Modifier.fillMaxSize()) {
                PersonTheme(getSharedPreferences("personColours", MODE_PRIVATE)) { choose ->
                    PlannerTheme { Screen(store, this@TodayActivity, choose) }
                }
                ScreenSleep(this@TodayActivity)
            }
        }
    }
}

@Composable
private fun Screen(store: Entries, activity: Activity, chooseColour: (String, PersonColour) -> Unit) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) { now = LocalDateTime.now(); delay((60 - now.second) * 1000L) }
    }
    val day = now.toLocalDate()
    var view by rememberSaveable { mutableStateOf("Day") }
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val month = YearMonth.from(day).plusMonths(monthOffset.toLong())
    val weekly = view == "Week" || view == "Meals"
    val firstDay = when {
        view == "Month" -> month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        weekly -> day.plusWeeks(weekOffset.toLong())
        else -> selectedDay ?: day
    }
    val days = when {
        view == "Month" -> (ChronoUnit.DAYS.between(firstDay, month.atEndOfMonth()).toInt() / 7 + 1) * 7
        weekly -> 7
        else -> 1
    }
    val dates = remember(firstDay, days) { List(days) { firstDay.plusDays(it.toLong()) } }
    val defaultDate = when {
        view == "Month" -> if (YearMonth.from(day) == month) day else month.atDay(1)
        day in dates -> day
        else -> firstDay
    }
    var example by remember { mutableStateOf(store.example) }
    var items by remember(example, day) { mutableStateOf(store.load(day)) }
    var filter by rememberSaveable { mutableStateOf("") }
    val people = (householdPeople + items.map { it.person }).distinct()
    val visible = items.filter { filter.isEmpty() || it.person == filter }
    fun update(rows: List<Entry>) { store.save(day, rows); items = rows; refreshReminders(activity) }
    var localForm by rememberSaveable(example, day.takeIf { example }) { mutableStateOf<Boolean?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var formDay by rememberSaveable { mutableStateOf(day) }
    var formPerson by rememberSaveable { mutableStateOf(everyone) }
    fun add(event: Boolean, date: LocalDate = defaultDate, person: String = filter.ifEmpty { everyone }) {
        formPerson = person
        editingId = null
        formDay = date
        localForm = event
    }
    fun editEntry(entry: Entry) {
        editingId = entry.id
        formDay = entry.taskDate ?: LocalDate.parse(entry.day)
        localForm = entry.time != null || entry.taskDate != null
    }
    val addSpoken: (SpokenPlan) -> String = { plan ->
        val date = plan.date
        val person = plan.person ?: everyone
        when {
            date == null -> { update(items + Entry(plan.title, person, day.toString())); "Added to the to-do list" }
            !example && activity.addToSyncedCalendar(person, plan.title, date, plan.time, plan.repeat) -> { refreshReminders(activity); "Added to the calendar" }
            else -> {
                update(items + Entry(plan.title, person, date.toString(), plan.time?.format(DateTimeFormatter.ofPattern("HH:mm")),
                    taskDate = date.takeIf { plan.time == null }))
                if (plan.repeat == Repeat.NEVER) "Added to this tablet only" else "Added once, on this tablet only. Repeats need a linked calendar."
            }
        }
    }
    localForm?.let { event ->
        val existing = items.find { it.id == editingId }
        if (editingId == null || existing != null) LocalEditor(event, formDay, people, formPerson, existing,
            { localForm = null }, delete = { entry ->
                update(items.filterNot { it.id == entry.id })
                localForm = null
            }) { title, person, time, date ->
            val saved = (existing ?: Entry(title, person, day.toString())).copy(title = title, person = person,
                day = date?.toString() ?: existing?.day ?: day.toString(), time = time, taskDate = date.takeIf { time == null })
            update(if (existing == null) items + saved else items.map { if (it.id == existing.id) saved else it })
            localForm = null
        }
    }

    var previewStart by rememberSaveable { mutableLongStateOf(0L) }
    var choosingSound by rememberSaveable { mutableStateOf(false) }
    if (choosingSound) ReminderSoundPicker(activity) { choosingSound = false }
    var choosingVoice by rememberSaveable { mutableStateOf(false) }
    var settingReminders by rememberSaveable { mutableStateOf(false) }
    var checkingUpdates by rememberSaveable { mutableStateOf(false) }
    if (checkingUpdates) UpdateCheck(activity) { checkingUpdates = false }
    if (settingReminders) ReminderSettings(activity) { settingReminders = false }
    var settingSleep by rememberSaveable { mutableStateOf(false) }
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    if (choosingTheme) ThemePicker { choosingTheme = false }
    if (settingSleep) ScreenSleepSettings(activity) { settingSleep = false }
    if (choosingVoice) SpokenVoicePicker(activity) { choosingVoice = false }
    var pickingColours by rememberSaveable { mutableStateOf(false) }
    if (pickingColours) ColourPicker(people, chooseColour) { pickingColours = false }
    var namingFamily by rememberSaveable { mutableStateOf(Household.newlyInstalled) }
    if (namingFamily) FamilyMembers { namingFamily = false }
    var choosingPlace by rememberSaveable { mutableStateOf(false) }
    if (choosingPlace) WeatherPlace { choosingPlace = false }
    var enteringKey by rememberSaveable { mutableStateOf(false) }
    if (enteringKey) SpeechKey { enteringKey = false }
    var options by rememberSaveable { mutableStateOf(false) }
    fun toggleTask(task: Entry) = update(items.map { if (it.id == task.id) it.copy(done = !it.done) else it })
    val step: (Int) -> Unit = { count ->
        when (view) {
            "Week", "Meals" -> weekOffset += count
            "Month" -> monthOffset += count
            else -> {
                val today = LocalDate.now()
                selectedDay = (selectedDay ?: today).plusDays(count.toLong()).takeUnless { it == today }
            }
        }
    }
    val showCurrent = { if (view == "Day") selectedDay = null else { weekOffset = 0; monthOffset = 0 } }
    val title = when {
        view == "To-do" -> "To-do list"
        view == "Shopping" -> "Shopping list"
        weekly -> "${firstDay.format(shortDateFormat)} – ${dates.last().format(shortDateFormat)}"
        view == "Month" -> month.format(monthFormat)
        else -> firstDay.format(dateFormat)
    }
    val caption = when (view) {
        "To-do" -> "${items.count { it.time == null && it.taskDate == null && !it.done }} to do"
        "Shopping" -> "Groceries"
        "Meals" -> "Meal plan"
        "Week" -> if (weekOffset == 0) "Next 7 days" else "Week"
        "Month" -> if (monthOffset == 0) "This month" else "Month"
        else -> when (ChronoUnit.DAYS.between(day, firstDay)) {
            0L -> "Today"
            1L -> "Tomorrow"
            -1L -> "Yesterday"
            else -> firstDay.year.toString()
        }
    } + if (example) " · Example household" else ""
    Column(Modifier.fillMaxSize().background(paper).imePadding()) {
        Header(title, caption, now.format(clockFormat),
            tab = view,
            unit = if (weekly) "week" else if (view == "Month") "month" else "day",
            currentLabel = if (weekly) "This week" else if (view == "Month") "This month" else "Today",
            step = if (weekly || view == "Month" || view == "Day") step else null,
            showCurrent = if ((weekly && weekOffset != 0) || (view == "Month" && monthOffset != 0) ||
                (view == "Day" && firstDay != day)) showCurrent else null,
            openOptions = { options = true }) { tab ->
            view = tab
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(line))
        ReminderPanel(activity, now, previewStart) { previewStart = 0L }
        val pageScroll = if (weekly) Modifier else Modifier.verticalScroll(rememberScrollState())
        Column(Modifier.then(pageScroll).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val settings: @Composable ((() -> Unit)?, (() -> Unit)?, (() -> Unit)?) -> Unit = { choose, refresh, localEvent ->
                if (options) PlannerDialog("Options", { options = false }) {
                    fun closing(action: () -> Unit): () -> Unit = { options = false; action() }
                    Setting(if (example) "Use my household" else "View example",
                        if (example) "Leave the example and show your own plans" else "Try the organiser with sample plans",
                        closing { store.example = !example; example = store.example; filter = "" })
                    Setting("Family members", "Add or remove the people in your household", closing { namingFamily = true })
                    Setting("Theme", "${Themes.current.name} · choose light, dark and other looks", closing { choosingTheme = true })
                    Setting("Family colours", "Choose a colour for each person", closing { pickingColours = true })
                    Setting("Weather location", Household.place?.name ?: "Choose the town for the forecast", closing { choosingPlace = true })
                    Setting("Speech key", if (onlineSpeechAvailable) "Spoken events and natural voices are on" else "Turn on spoken events and natural voices",
                        closing { enteringKey = true })
                    Setting("Reminder sound", "Pick the sound reminders play", closing { choosingSound = true })
                    Setting("Reminders", reminderSummary(ReminderRules.load(activity)), closing { settingReminders = true })
                    if (onlineSpeechAvailable) {
                        Setting("Shopping voice", "Pick who reads shopping items back", closing { choosingVoice = true })
                    }
                    Setting("Screen sleep", if (Presence.sleeps) "Goes dark after ${sleepDelayLabel(Presence.seconds)} with nobody about" else "Darken the screen when nobody is about",
                        closing { settingSleep = true })
                    Setting("Test reminder", "Show, sound and send an example reminder", closing {
                        previewStart = System.currentTimeMillis() + 3_600_000L
                        val rules = ReminderRules.load(activity)
                        val sent = System.currentTimeMillis()
                        val message = spokenReminder("Calendar reminder test", previewStart, sent, ZoneId.systemDefault())
                        postReminder(activity, "sound-test", "Calendar reminder", "Reminder sound test", rules.tone)
                        if (rules.voice) ReminderOutput.say(activity, message, rules.tone)
                        ReminderOutput.send(rules.webhooks, reminderPayload(message, "Calendar reminder test", everyone, previewStart, "test", sent, ZoneId.systemDefault()))
                    })
                    if (choose != null) Setting("Calendars", "Link a synced calendar to the family and to each person", closing(choose))
                    if (refresh != null) Setting("Refresh calendar", "Ask this tablet to sync now", closing(refresh))
                    if (localEvent != null) Setting("Add tablet-only event", "Keep an event on this tablet, not in the synced calendar", closing(localEvent))
                    Setting("Open iCloud Calendar", "Opens in the browser", closing {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.icloud.com/calendar/")))
                    })
                    Setting("Updates", "Version ${BuildConfig.VERSION_NAME} · check for a newer one", closing { checkingUpdates = true })
                    ButtonRow { Action("Close") { options = false } }
                }
            }
            if (view == "Day") WeatherPanel(activity, day, firstDay)
            val localEvents = visible.filter { it.time != null || it.taskDate != null }
                .map { if (it.time == null) it.copy(time = "All day", day = it.taskDate.toString()) else it }
            if (view == "Meals") {
                settings(null, null, null)
                val prefs = activity.getSharedPreferences(if (example) "exampleMeals" else "householdMeals", Activity.MODE_PRIVATE)
                key(example, firstDay) { MealPlanner(dates, day, prefs) }
                return@Column
            }
            if (view == "Shopping") {
                settings(null, null, null)
                key(example) { ShoppingList(activity.getSharedPreferences("shopping", Activity.MODE_PRIVATE), example) }
                return@Column
            }
            if (view == "To-do") {
                settings(null, null, null)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    SpokenPlanButton("Speak a to-do", people, day, false, addSpoken)
                }
                TaskBoard(items.filter { it.time == null && it.taskDate == null }, { person -> add(false, person = person) },
                    { editEntry(it) }, { toggleTask(it) })
                return@Column
            }
            val rows: @Composable (List<Entry>, ((CalendarEvent?) -> Unit)?) -> Unit = { synced, edit ->
                val events = (localEvents + synced).sortedWith(compareBy({ it.time != "All day" && it.time != "Ongoing" }, { it.time }))
                val grouped = events.groupBy { it.day }
                val open: (Entry) -> (() -> Unit)? = { item ->
                    val event = item.calendarEvent
                    when {
                        event != null && edit != null -> ({ edit(event) })
                        item.id.startsWith("calendar:") -> null
                        else -> ({ editEntry(item) })
                    }
                }
                if (view == "Month") {
                    MonthGrid(dates, month, day, grouped) { date ->
                        selectedDay = date
                        view = "Day"
                    }
                } else if (view == "Week") {
                    WeekGrid(dates, day, now, grouped, open)
                } else {
                    val entries = grouped[firstDay.toString()].orEmpty()
                    Panel("Calendar", Modifier.fillMaxWidth()) {
                        if (entries.isEmpty()) Hint("Nothing in the calendar.")
                        entries.forEach { item -> ItemRow(item, firstDay == day && item.isOver(now), open(item)) }
                    }
                }
            }
            val calendar: @Composable (List<Entry>, String?, (() -> Unit)?, ((CalendarEvent?) -> Unit)?, (() -> Unit)?) -> Unit =
                { synced, status, refresh, edit, choose ->
                    settings(choose, refresh, if (edit != null) ({ add(true) }) else null)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val who: @Composable (Modifier) -> Unit = { mod ->
                            Row(mod.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Action("All", filter.isEmpty()) { filter = "" }
                                Spacer(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(line))
                                (householdPeople.drop(1) + everyone + people).distinct().forEach { person ->
                                    ColourButton(person, personColour(person), person == filter) { filter = person }
                                }
                            }
                        }
                        val create: @Composable () -> Unit = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SpokenPlanButton("Speak an event", people, day, true, addSpoken)
                                Action("Add event", true) { if (edit != null) edit(null) else add(true) }
                            }
                        }
                        if (maxWidth >= 700.dp) Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) { who(Modifier.weight(1f)); create() }
                        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { who(Modifier.fillMaxWidth()); create() }
                    }
                    if (status != null) Label(status, 15, muted)
                    rows(synced.filter { filter.isEmpty() || it.person == filter }, edit)
                }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (example) calendar(emptyList(), null, null, null, null)
                else CalendarSchedule(activity, firstDay, dates.size, now, defaultDate, people) { synced, status, refresh, edit, choose ->
                    calendar(synced, status, refresh, edit, choose)
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, caption: String, clock: String, tab: String?, unit: String, currentLabel: String, step: ((Int) -> Unit)?,
                   showCurrent: (() -> Unit)?, openOptions: () -> Unit, chooseTab: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(card)) {
        val wide = maxWidth >= 1150.dp
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Caption(caption)
                    Label(title, 26, bold = true, lines = 1)
                }
                if (showCurrent != null) Action(currentLabel, onClick = showCurrent)
                if (step != null) {
                    IconAction(Glyph.PREVIOUS, "Previous $unit") { step(-1) }
                    IconAction(Glyph.NEXT, "Next $unit") { step(1) }
                }
                if (wide) Tabs(tabNames, tab, chooseTab)
                Label(clock, 26, bold = true, modifier = Modifier.padding(start = 6.dp))
                IconAction(Glyph.SETTINGS, "Options", openOptions)
            }
            if (!wide) Tabs(tabNames, tab, chooseTab)
        }
    }
}

@Composable
private fun Panel(title: String, modifier: Modifier, addLabel: String = "", add: (() -> Unit)? = null,
                  content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.surface().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(title, 22, bold = true, modifier = Modifier.weight(1f))
            if (add != null) IconAction(Glyph.ADD, addLabel, add)
        }
        content()
    }
}

@Composable
private fun WeekGrid(dates: List<LocalDate>, currentDay: LocalDate, now: LocalDateTime, events: Map<String, List<Entry>>,
                     edit: (Entry) -> (() -> Unit)?) {
    val gap = 8.dp
    val shape = RoundedCornerShape(12.dp)
    val columnShape = RoundedCornerShape(18.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val units = if (currentDay in dates) dates.size + 1 else dates.size
        val width = ((maxWidth - gap * (dates.size - 1)) / units).coerceAtLeast(105.dp)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                dates.forEach { date ->
                    val today = date == currentDay
                    val weekday = date.format(weekdayFormat)
                    Column(Modifier.width(if (today) width * 2 else width).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Caption(if (today) "Today · $weekday" else weekday, if (today) accent else muted)
                        Label(date.dayOfMonth.toString(), 28, if (today) accent else ink, bold = true)
                    }
                }
            }
            key(dates.first()) {
                Row(Modifier.verticalScroll(rememberScrollState()).height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                    dates.forEach { date ->
                        val today = date == currentDay
                        Column(Modifier.width(if (today) width * 2 else width).heightIn(min = 360.dp).fillMaxHeight()
                            .background(card, columnShape)
                            .border(if (today) 2.dp else 1.dp, if (today) accent else line, columnShape)) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val entries = events[date.toString()].orEmpty()
                                if (today && entries.isEmpty()) Box(Modifier.padding(horizontal = 6.dp)) { Hint("No events") }
                                entries.forEach { item ->
                                    val open = edit(item)
                                    val action = if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier
                                    val colour = personColour(item.person)
                                    val over = item.isOver(now)
                                    val edge = if (over) 4.dp else 8.dp
                                    Column(Modifier.fillMaxWidth().alpha(if (over) 0.5f else 1f).clip(shape).background(colour.tint)
                                        .drawBehind { drawRect(colour.accent, size = Size(4.dp.toPx(), size.height)) }
                                        .then(action).padding(start = 14.dp, end = 10.dp, top = edge, bottom = edge)) {
                                        if (over) Label(listOfNotNull(item.time, item.title).joinToString(" · "), 14, lines = 1) else {
                                            item.time?.let { Label(it, 14, bold = true) }
                                            Label(item.title, if (today) 21 else 17, bold = true)
                                            Label(item.person, 13)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: Entry, over: Boolean, edit: (() -> Unit)?) {
    val action = if (edit == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Edit ${item.title}", onClick = edit)
    val colour = personColour(item.person)
    if (over) {
        Row(Modifier.fillMaxWidth().alpha(0.5f).clip(rowShape).background(colour.tint).then(action).heightIn(min = 36.dp)
            .padding(start = 16.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            item.time?.let { Label(it, 15, modifier = Modifier.width(72.dp)) }
            Label(item.title, 15, modifier = Modifier.weight(1f), lines = 1)
            Label(item.person, 13)
        }
        return
    }
    Row(Modifier.fillMaxWidth().clip(rowShape).background(colour.tint).then(action).heightIn(min = 62.dp)
        .padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.time != null) {
            Label(item.time, 18, bold = true, modifier = Modifier.width(88.dp).padding(start = 12.dp))
            Spacer(Modifier.width(4.dp).height(36.dp).background(colour.accent, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(12.dp))
        } else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Label(item.title, 20, bold = true, done = item.done); Label(item.person, 14) }
    }
}

@Composable
private fun TaskCheckbox(item: Entry, toggle: () -> Unit) {
    Tick(item.done, "Complete ${item.title}", personColour(item.person).accent, toggle)
}

@Composable
private fun TaskBoard(tasks: List<Entry>, add: (String) -> Unit,
                      edit: (Entry) -> Unit, toggle: (Entry) -> Unit) {
    val owners = (householdPeople.drop(1) + everyone + tasks.map { it.person }).distinct()
    val byPerson = tasks.sortedBy { it.done }.groupBy { it.person }
    val gap = 10.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = ((maxWidth + gap) / (176.dp + gap)).toInt().coerceIn(1, 5)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            owners.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    group.forEach { person ->
                        val colour = personColour(person)
                        val owned = byPerson[person].orEmpty()
                        Column(Modifier.weight(1f).fillMaxHeight().background(colour.tint, cardShape).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Label(person, 21, bold = true, modifier = Modifier.weight(1f), lines = 1)
                                IconAction(Glyph.ADD, "Add to-do for $person") { add(person) }
                            }
                            if (owned.isEmpty()) Box(Modifier.padding(horizontal = 6.dp)) { Label("Nothing to do", 15) }
                            owned.forEach { task ->
                                Row(Modifier.fillMaxWidth().clip(rowShape).background(card)
                                    .clickable(role = Role.Button, onClickLabel = "Edit ${task.title}") { edit(task) }
                                    .padding(top = 6.dp, bottom = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TaskCheckbox(task) { toggle(task) }
                                    Label(task.title, 18, bold = true, done = task.done, modifier = Modifier.weight(1f))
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
