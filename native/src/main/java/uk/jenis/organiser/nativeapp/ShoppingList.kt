package uk.jenis.organiser.nativeapp

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private data class Grocery(val name: String, val bought: Boolean = false, val id: String = UUID.randomUUID().toString(),
                           val added: LocalDate? = LocalDate.now(), val locked: Boolean = false)

private val addedWeekday = DateTimeFormatter.ofPattern("EEE", Locale.UK)
private val addedMonth = DateTimeFormatter.ofPattern("MMMM", Locale.UK)

internal fun addedLabel(date: LocalDate): String {
    val day = date.dayOfMonth
    val suffix = if (day in 11..13) "th" else when (day % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "${date.format(addedWeekday)} $day$suffix ${date.format(addedMonth)}"
}

@Composable
internal fun ShoppingList(prefs: SharedPreferences, example: Boolean) {
    val key = if (example) "example" else "household"
    var items by remember(key) {
        val array = JSONArray(prefs.getString(key, "[]"))
        mutableStateOf(List(array.length()) { index ->
            val row = array.getJSONObject(index)
            Grocery(row.getString("name"), row.getBoolean("bought"), row.getString("id"),
                row.optString("added").takeIf { it.isNotEmpty() }?.let(LocalDate::parse), row.optBoolean("locked"))
        })
    }
    fun save(rows: List<Grocery>) {
        val data = JSONArray()
        rows.forEach { data.put(JSONObject().put("name", it.name).put("bought", it.bought).put("id", it.id).put("added", it.added?.toString()).put("locked", it.locked)) }
        prefs.edit().putString(key, data.toString()).apply()
        items = rows
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf("") }
    var voice by remember { mutableStateOf("") }
    var spoken by remember(key) { mutableStateOf(emptyList<String>()) }
    fun undoSpoken(): String? {
        val last = items.lastOrNull { it.id in spoken } ?: return null
        spoken = spoken - last.id
        save(items - last)
        return last.name
    }
    fun reset() { draft = ""; editing = null; error = "" }
    Row(Modifier.fillMaxWidth().surface().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Field("Item and quantity", draft) { draft = it; error = "" }
        }
        VoiceEntry({ voice = it }, { undoSpoken() }) { heard ->
            val added = heard.map { Grocery(it) }
            spoken = spoken + added.map { it.id }
            save(items + added)
            error = ""
        }
        if (editing != null) {
            DangerAction("Delete") { save(items.filterNot { it.id == editing }); reset() }
            Action("Cancel") { reset() }
        }
        Action(if (editing == null) "Add item" else "Save", true) {
            val name = draft.trim()
            if (name.isEmpty()) error = "Enter or say an item first."
            else {
                save(if (editing == null) items + Grocery(name)
                    else items.map { if (it.id == editing) it.copy(name = name) else it })
                reset()
            }
        }
    }
    val undoable = items.lastOrNull { it.id in spoken }
    if (voice.isNotEmpty()) Label(voice, 17, muted, modifier = Modifier.padding(start = 6.dp))
    if (error.isNotEmpty()) Label(error, 16, danger)
    var clearing by rememberSaveable { mutableStateOf<Boolean?>(null) }
    clearing?.let { bought ->
        val count = items.count { it.bought == bought && !it.locked }
        val kept = items.count { it.bought == bought && it.locked }
        PlannerDialog(if (bought) "Clear bought items?" else "Clear the to-buy list?", { clearing = null }) {
            Label("This removes $count ${if (count == 1) "item" else "items"} and can’t be undone.", 18)
            if (kept > 0) Label(if (bought) "Locked items go back on the to-buy list." else "Locked items stay on the list.", 16, muted)
            ButtonRow {
                Action("Keep") { clearing = null }
                DangerAction(if (bought) "Clear bought" else "Clear list", true) {
                    save(items.filter { it.bought != bought || it.locked }.map { if (it.locked) it.copy(bought = false) else it })
                    clearing = null
                }
            }
        }
    }
    var sending by rememberSaveable { mutableStateOf(false) }
    if (sending) ShoppingCode(items.filter { !it.bought }.map { it.name }) { sending = false }
    if (items.isEmpty()) Hint("Your shopping list is empty.")
    for (bought in listOf(false, true)) {
        val rows = items.filter { it.bought == bought }.reversed()
        if (rows.isEmpty()) continue
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Caption("${if (bought) "Bought" else "To buy"} · ${rows.size}", modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!bought && undoable != null) DangerAction("Delete “${undoable.name}”") { undoSpoken() }
                if (!bought) Action("Send to phone") { sending = true }
                DangerAction(if (bought) "Clear bought" else "Clear list") { clearing = bought }
            }
        }
        Column(Modifier.fillMaxWidth().surface().padding(vertical = 6.dp)) {
            rows.forEachIndexed { index, item ->
                if (index > 0) Spacer(Modifier.padding(start = 60.dp).fillMaxWidth().height(1.dp).background(line))
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Tick(item.bought, "Bought ${item.name}") {
                        save(items.map { if (it.id == item.id) it.copy(bought = !it.bought) else it })
                    }
                    Box(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Edit item") {
                        editing = item.id; draft = item.name; error = ""
                    }.padding(horizontal = 8.dp, vertical = 14.dp)) { Label(item.name, 20, done = item.bought) }
                    item.added?.let { Label(addedLabel(it), 15, muted, modifier = Modifier.padding(end = 14.dp)) }
                    Box(Modifier.padding(end = 12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Action(if (item.locked) "Locked" else "Lock", item.locked) {
                                save(items.map { if (it.id == item.id) it.copy(locked = !it.locked) else it })
                            }
                            if (!item.locked) DangerAction("Delete") {
                                save(items.filterNot { it.id == item.id })
                                if (editing == item.id) reset()
                            }
                        }
                    }
                }
            }
        }
    }
}
