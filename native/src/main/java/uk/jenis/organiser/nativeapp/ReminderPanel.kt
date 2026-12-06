package uk.jenis.organiser.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class PanelEvent(val key: String, val title: String, val start: Long)
private val eventDate = DateTimeFormatter.ofPattern("EEEE d MMM · HH:mm", Locale.UK)

@Composable
internal fun ReminderPanel(context: Context, now: LocalDateTime, previewStart: Long, closePreview: () -> Unit) {
    val prefs = remember(context) { context.getSharedPreferences("reminders", Context.MODE_PRIVATE) }
    var events by remember { mutableStateOf(emptyList<PanelEvent>()) }
    DisposableEffect(prefs) {
        fun reload() {
            val rows = JSONArray(prefs.getString("banners", "[]"))
            val dismissed = prefs.getStringSet("dismissed", emptySet()).orEmpty()
            events = buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONArray(index)
                    val key = row.getString(0)
                    if (key !in dismissed) add(PanelEvent(key, row.getString(1), row.getLong(2)))
                }
            }
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "banners" || key == "dismissed") reload()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        reload()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val zone = ZoneId.systemDefault()
    val upcoming = events.filter { it.start > now.atZone(zone).toInstant().toEpochMilli() }
    val preview = previewStart > now.atZone(zone).toInstant().toEpochMilli()
    val event = if (preview) PanelEvent("sound-test", "Example appointment", previewStart)
                else upcoming.firstOrNull() ?: return
    val start = Instant.ofEpochMilli(event.start).atZone(zone)
    val minutes = (Duration.between(now.atZone(zone), start).seconds.coerceAtLeast(0) + 59) / 60
    val timing = when {
        minutes <= 60 -> "In ${minutes.coerceAtLeast(1)} min"
        start.toLocalDate() == now.toLocalDate() -> "Later today"
        else -> "Tomorrow"
    }
    Row(Modifier.fillMaxWidth().background(ink).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.width(5.dp).height(68.dp).background(Color(0xffefbc69)))
        Column(Modifier.weight(1f)) {
            val count = if (!preview && upcoming.size > 1) " · 1 of ${upcoming.size}" else ""
            Label((if (preview) "Test reminder" else timing) + count, 17, Color(0xffefcc91), bold = true)
            Label(event.title, 30, paper, bold = true)
            Label(start.format(eventDate), 18, paper)
        }
        Action("Got it") {
            if (preview) closePreview() else acknowledgeReminder(context, event.key)
        }
    }
}
