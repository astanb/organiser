package uk.jenis.organiser.nativeapp

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

internal val householdPeople = listOf("Family", "Jeni", "Alex", "Bella", "Remy")

internal data class PersonColour(val name: String, val tint: Color, val accent: Color)
private val palette = listOf(
    PersonColour("Coral", Color(0xfff4d9c9), Color(0xffae593c)),
    PersonColour("Amber", Color(0xfff5e4b3), Color(0xff97651b)),
    PersonColour("Blue", Color(0xffd4e6f5), Color(0xff386f9a)),
    PersonColour("Lilac", Color(0xffeadef1), Color(0xff805493)),
    PersonColour("Green", Color(0xffcee9ce), Color(0xff417944)),
    PersonColour("Teal", Color(0xffcce9e3), Color(0xff31796b)),
    PersonColour("Rose", Color(0xfff4d9e2), Color(0xffa64c71)),
    PersonColour("Slate", Color(0xffdce3e8), Color(0xff566b79))
)
private val savedColours = compositionLocalOf<Map<String, String>> { emptyMap() }
private fun personKey(name: String) = name.trim().lowercase(Locale.ROOT)

@Composable
internal fun PersonTheme(prefs: SharedPreferences, content: @Composable ((String, PersonColour) -> Unit) -> Unit) {
    var choices by remember(prefs) { mutableStateOf(prefs.all.mapValues { it.value.toString() }) }
    CompositionLocalProvider(savedColours provides choices) {
        content { person, colour ->
            val key = personKey(person)
            prefs.edit().putString(key, colour.name).apply()
            choices = choices + (key to colour.name)
        }
    }
}

@Composable
internal fun personColour(name: String): PersonColour {
    val key = personKey(name)
    val selected = savedColours.current[key]
    return palette.find { it.name == selected } ?: palette[householdPeople.indexOfFirst { personKey(it) == key }
        .takeIf { it >= 0 } ?: Math.floorMod(key.hashCode(), palette.size)]
}

@Composable
internal fun ColourButton(text: String, colour: PersonColour, selected: Boolean, click: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.background(colour.tint, shape).border(if (selected) 3.dp else 1.dp, colour.accent, shape)
        .clickable(role = Role.Button, onClick = click).heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Label(text, 17, bold = selected)
    }
}

@Composable
internal fun ColourPicker(people: List<String>, choose: (String, PersonColour) -> Unit, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf("Remy") }
    PlannerDialog("Family colours", close) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            people.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { ColourButton(it, personColour(it), it == selected) { selected = it } }
                }
            }
        }
        Label("Colour for $selected", 20, bold = true)
        palette.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { ColourButton(it.name, it, personColour(selected) == it) { choose(selected, it) } }
            }
        }
        Action("Done", true, close)
    }
}
