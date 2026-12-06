package uk.jenis.organiser.nativeapp

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Meal(val label: String, val tint: Color) {
    BREAKFAST("Breakfast", Color(0xfff5e4b3)),
    LUNCH("Lunch", Color(0xffd8e8d0)),
    DINNER("Dinner", Color(0xffe5ddeb))
}

private val headingDate = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private val editorDate = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)

@Composable
internal fun MealPlanner(dates: List<LocalDate>, today: LocalDate, prefs: SharedPreferences) {
    var selectedDate by rememberSaveable { mutableStateOf(today) }
    var selectedMeal by rememberSaveable { mutableStateOf<Meal?>(null) }
    val meals = remember(prefs) {
        mutableStateMapOf<String, String>().apply {
            prefs.all.forEach { (key, value) -> if (value is String) put(key, value) }
        }
    }
    selectedMeal?.let { meal ->
        val key = "$selectedDate/${meal.name}"
        val original = meals[key]
        var draft by rememberSaveable(key) { mutableStateOf(original.orEmpty()) }
        var confirming by rememberSaveable(key) { mutableStateOf(false) }
        var error by rememberSaveable(key) { mutableStateOf(false) }
        fun dismiss() { if (confirming) confirming = false else selectedMeal = null }
        BackHandler(onBack = ::dismiss)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            PlannerSheet(if (confirming) "Remove meal?" else meal.label) {
                Label(selectedDate.format(editorDate), 18)
                if (confirming) {
                    Label(original.orEmpty(), 22, bold = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action("Keep meal") { confirming = false }
                        Action("Remove meal", true) {
                            prefs.edit().remove(key).apply()
                            meals.remove(key)
                            selectedMeal = null
                        }
                    }
                } else {
                    Field("Meal", draft) { draft = it; error = false }
                    if (error) Label("Enter a meal first.", 16)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (original != null) Action("Remove") { confirming = true }
                        Action("Cancel") { selectedMeal = null }
                        Action("Save", true) {
                            val name = draft.trim()
                            if (name.isEmpty()) error = true else {
                                prefs.edit().putString(key, name).apply()
                                meals[key] = name
                                selectedMeal = null
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val shape = RoundedCornerShape(10.dp)
    val gap = 6.dp
    val labelWidth = 108.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gridWidth = maxOf(maxWidth, labelWidth + (108.dp + gap) * dates.size)
        val gridHeight = maxOf(maxHeight, 320.dp)
        Column(Modifier.horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())
            .size(gridWidth, gridHeight), verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Spacer(Modifier.width(labelWidth))
                dates.forEach { date ->
                    val current = date == today
                    Box(Modifier.weight(1f).background(if (current) ink else card, shape)
                        .padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Label(date.format(headingDate), 18, if (current) Color.White else ink, bold = true)
                    }
                }
            }
            Meal.entries.forEach { meal ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Box(Modifier.width(labelWidth).fillMaxHeight().background(meal.tint, shape).padding(8.dp),
                        contentAlignment = Alignment.CenterStart) { Label(meal.label, 19, bold = true) }
                    dates.forEach { date ->
                        val name = meals["$date/${meal.name}"]
                        Box(Modifier.weight(1f).fillMaxHeight()
                            .background(if (name == null) card else meal.tint, shape).border(1.dp, line, shape)
                            .clickable(role = Role.Button, onClickLabel = "${meal.label}, ${date.format(headingDate)}") {
                                selectedDate = date; selectedMeal = meal
                            }.padding(10.dp), contentAlignment = Alignment.Center) {
                            Label(name ?: "+", if (name == null) 24 else 18, bold = name != null)
                        }
                    }
                }
            }
        }
    }
}
