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
import java.util.UUID

private data class Grocery(val name: String, val bought: Boolean = false, val id: String = UUID.randomUUID().toString())

@Composable
internal fun ShoppingList(prefs: SharedPreferences, example: Boolean) {
    val key = if (example) "example" else "household"
    var items by remember(key) {
        val array = JSONArray(prefs.getString(key, "[]"))
        mutableStateOf(List(array.length()) { index ->
            val row = array.getJSONObject(index)
            Grocery(row.getString("name"), row.getBoolean("bought"), row.getString("id"))
        })
    }
    fun save(rows: List<Grocery>) {
        val data = JSONArray()
        rows.forEach { data.put(JSONObject().put("name", it.name).put("bought", it.bought).put("id", it.id)) }
        prefs.edit().putString(key, data.toString()).apply()
        items = rows
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf("") }
    fun reset() { draft = ""; editing = null; error = "" }
    if (example) Label("Example household", 15)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Field("Item and quantity", draft) { draft = it; error = "" }
        }
        VoiceEntry { draft = listOf(draft.trim(), it).filter { part -> part.isNotEmpty() }.joinToString(" "); error = "" }
        if (editing != null) Action("Cancel") { reset() }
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
    if (error.isNotEmpty()) Label(error, 16)
    if (items.isEmpty()) Label("Your shopping list is empty.", 18)
    for (bought in listOf(false, true)) {
        val rows = items.filter { it.bought == bought }
        if (rows.isNotEmpty()) Label(if (bought) "Bought" else "To buy", 22, bold = true)
        rows.forEach { item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).toggleable(item.bought, role = Role.Checkbox) {
                    save(items.map { if (it.id == item.id) it.copy(bought = !it.bought) else it })
                }.semantics { contentDescription = "Bought ${item.name}" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).border(2.dp, ink, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                        if (item.bought) Label("✓", 17)
                    }
                }
                Box(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Edit item") {
                    editing = item.id; draft = item.name; error = ""
                }.padding(12.dp)) { Label(item.name, 21, done = item.bought) }
            }
        }
    }
}
