package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@Composable
internal fun FamilyMembers(close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    PlannerDialog("Family members", close) {
        Label("Each person gets a colour, a to-do column and a calendar filter. “$everyone” is always there for things that aren’t one person’s.", 16, muted)
        Household.people.forEach { person ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(person, 20, bold = true, modifier = Modifier.weight(1f))
                DangerAction("Remove") { Household.keepPeople(Household.people - person) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Field("Name", name) { name = it; error = "" } }
            Action("Add", true) {
                val added = name.trim()
                when {
                    added.isEmpty() -> error = "Enter a name first."
                    householdPeople.any { it.equals(added, ignoreCase = true) } -> error = "$added is already here."
                    else -> { Household.keepPeople(Household.people + added); name = "" }
                }
            }
        }
        if (error.isNotEmpty()) Label(error, 16, danger)
        Label("Removing someone keeps their existing events and to-dos.", 14, muted)
        ButtonRow { Action("Done", true, close) }
    }
}

private fun findPlaces(name: String): List<Pair<String, Place>> {
    val query = URLEncoder.encode(name, "UTF-8")
    val connection = URL("https://geocoding-api.open-meteo.com/v1/search?name=$query&count=6&language=en&format=json")
        .openConnection() as HttpURLConnection
    connection.connectTimeout = 8000
    connection.readTimeout = 8000
    val found = try { JSONObject(connection.inputStream.bufferedReader().use { it.readText() }) } finally { connection.disconnect() }
    val results = found.optJSONArray("results") ?: return emptyList()
    return List(results.length()) { index ->
        val row = results.getJSONObject(index)
        val region = listOf(row.optString("admin1"), row.optString("country")).filter { it.isNotEmpty() }.joinToString(", ")
        region to Place(row.getString("name"), row.getDouble("latitude"), row.getDouble("longitude"))
    }
}

@Composable
internal fun WeatherPlace(close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var matches by remember { mutableStateOf(emptyList<Pair<String, Place>>()) }
    val scope = rememberCoroutineScope()
    PlannerDialog("Weather location", close) {
        Label(Household.place?.let { "Showing the forecast for ${it.name}." } ?: "Search for your town to show its forecast.", 16, muted)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Field("Town or city", name) { name = it } }
            Action("Search", true) {
                val wanted = name.trim()
                if (wanted.isEmpty()) status = "Enter a town first." else scope.launch {
                    status = "Searching…"
                    matches = emptyList()
                    val found = withContext(Dispatchers.IO) { runCatching { findPlaces(wanted) }.getOrNull() }
                    matches = found.orEmpty()
                    status = when {
                        found == null -> "Couldn’t search. Check the internet connection."
                        found.isEmpty() -> "No places found with that name."
                        else -> ""
                    }
                }
            }
        }
        if (status.isNotEmpty()) Label(status, 16, muted)
        matches.forEach { (region, place) ->
            Setting(place.name, region) { Household.keepPlace(place); close() }
        }
        ButtonRow { Action("Close", onClick = close) }
    }
}

@Composable
internal fun SpeechKey(close: () -> Unit) {
    var key by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    PlannerDialog("Speech key", close) {
        Label("A free Groq key turns on spoken events and to-dos, better recognition and natural voices. " +
            "Create one at console.groq.com/keys and type it here.", 16, muted)
        Label(if (onlineSpeechAvailable) "A key is in use on this tablet." else "No key yet. Voice shopping uses the tablet’s own recogniser.", 16)
        Field("Groq key", key, plain = true) { key = it; status = "" }
        if (status.isNotEmpty()) Label(status, 16, muted)
        ButtonRow {
            Action("Close", onClick = close)
            if (onlineSpeechAvailable) DangerAction("Remove key") { Household.keepSpeechKey(""); status = "Removed."; key = "" }
            Action("Save", true) {
                val entered = key.trim()
                if (entered.isEmpty()) status = "Enter the key first." else scope.launch {
                    status = "Checking…"
                    val works = withContext(Dispatchers.IO) { speechKeyWorks(entered) }
                    if (works) { Household.keepSpeechKey(entered); close() }
                    else status = "That key didn’t work. Check it and the internet connection."
                }
            }
        }
    }
}
