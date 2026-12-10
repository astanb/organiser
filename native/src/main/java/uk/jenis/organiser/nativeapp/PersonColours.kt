package uk.jenis.organiser.nativeapp

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

internal data class OwnedTitle(val person: String, val title: String)

internal fun ownedTitle(raw: String, people: List<String>, calendarOwner: String = everyone): OwnedTitle {
    val parts = raw.split(':', limit = 2)
    val owner = (people + everyone).find { parts.size == 2 && it.equals(currentName(parts[0].trim()), ignoreCase = true) }
    return if (owner == null || parts[1].isBlank()) OwnedTitle(calendarOwner, raw) else OwnedTitle(owner, parts[1].trim())
}

internal fun titleInCalendar(person: String, title: String, calendarOwner: String) =
    if (person == calendarOwner) title else "$person: $title"

internal data class PersonColour(val name: String, val tint: Color, val accent: Color)
private val pastels = listOf(
    PersonColour("Coral", Color(0xfff4d9c9), Color(0xffae593c)),
    PersonColour("Amber", Color(0xfff5e4b3), Color(0xff97651b)),
    PersonColour("Blue", Color(0xffd4e6f5), Color(0xff386f9a)),
    PersonColour("Lilac", Color(0xffeadef1), Color(0xff805493)),
    PersonColour("Green", Color(0xffcee9ce), Color(0xff417944)),
    PersonColour("Teal", Color(0xffcce9e3), Color(0xff31796b)),
    PersonColour("Rose", Color(0xfff4d9e2), Color(0xffa64c71)),
    PersonColour("Slate", Color(0xffdce3e8), Color(0xff566b79))
)
private val palette get() = pastels.map {
    PersonColour(it.name, Themes.current.personTint(it.tint, it.accent), Themes.current.strong(it.accent))
}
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
    val selected = savedColours.current[key] ?: savedColours.current["family"].takeIf { name == everyone }
    val palette = palette
    return palette.find { it.name == selected } ?: palette[householdPeople.indexOfFirst { personKey(it) == key }
        .takeIf { it >= 0 } ?: Math.floorMod(key.hashCode(), palette.size)]
}

@Composable
internal fun ColourButton(text: String, colour: PersonColour, selected: Boolean, click: () -> Unit) {
    val shape = RoundedCornerShape(23.dp)
    Row(Modifier.heightIn(min = 46.dp).clip(shape).background(colour.tint)
        .border(2.dp, if (selected) colour.accent else colour.tint, shape)
        .clickable(role = Role.Button, onClick = click).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(12.dp).background(colour.accent, CircleShape))
        Label(text, 17, bold = true)
    }
}

@Composable
internal fun ColourPicker(people: List<String>, choose: (String, PersonColour) -> Unit, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(people.last()) }
    PlannerDialog("Family colours", close) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            people.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { ColourButton(it, personColour(it), it == selected) { selected = it } }
                }
            }
        }
        Caption("Colour for $selected", modifier = Modifier.padding(top = 6.dp))
        palette.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { ColourButton(it.name, it, personColour(selected) == it) { choose(selected, it) } }
            }
        }
        ButtonRow { Action("Done", true, close) }
    }
}
