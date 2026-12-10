package uk.jenis.organiser.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class PanelEvent(val key: String, val title: String, val start: Long, val person: String)
private val eventDate = DateTimeFormatter.ofPattern("EEEE d MMM · HH:mm", Locale.UK)
private const val restMillis = 6_000L
private const val edgeOn = 90f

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
                    if (key !in dismissed) {
                        add(PanelEvent(key, row.getString(1), row.getLong(2), currentName(row.optString(3, everyone))))
                    }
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
    val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
    val upcoming = events.filter { it.start > nowMillis }
    val preview = previewStart > nowMillis
    val several = !preview && upcoming.size > 1
    var turn by remember { mutableStateOf(0) }
    var skips by remember { mutableStateOf(0) }
    val tilt = remember { Animatable(0f) }
    LaunchedEffect(several, upcoming.size) {
        tilt.snapTo(0f)
        while (several) {
            val seen = skips
            withTimeoutOrNull(restMillis) { snapshotFlow { skips }.first { it != seen } }
            tilt.animateTo(edgeOn, tween(260, easing = FastOutLinearInEasing))
            turn += 1
            tilt.snapTo(-edgeOn)
            tilt.animateTo(0f, tween(340, easing = LinearOutSlowInEasing))
        }
    }

    val position = if (several) turn % upcoming.size else 0
    val event = if (preview) PanelEvent("sound-test", "Example appointment", previewStart, everyone)
                else upcoming.getOrNull(position) ?: return
    val colour = personColour(event.person)
    val start = Instant.ofEpochMilli(event.start).atZone(zone)
    val minutes = (Duration.between(now.atZone(zone), start).seconds.coerceAtLeast(0) + 59) / 60
    val timing = when {
        preview -> "Test reminder"
        minutes <= 60 -> "In ${minutes.coerceAtLeast(1)} min"
        start.toLocalDate() == now.toLocalDate() -> "Later today"
        else -> "Tomorrow"
    }
    val heading = listOfNotNull(timing, event.person.takeUnless { it == everyone }).joinToString(" · ")
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)
        .graphicsLayer {
            rotationX = tilt.value
            cameraDistance = 14f * density
        }
        .background(colour.tint, cardShape)
        .clickable(remember { MutableInteractionSource() }, null, enabled = several) { skips += 1 }
        .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.width(5.dp).height(64.dp).background(colour.accent, RoundedCornerShape(3.dp)))
        Column(Modifier.weight(1f)) {
            Caption(heading, colour.accent)
            Label(event.title, 26, bold = true, lines = 1)
            Label(start.format(eventDate), 17)
        }
        if (several) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            upcoming.indices.forEach { index ->
                Box(Modifier.size(9.dp).background(colour.accent.copy(alpha = if (index == position) 1f else 0.3f), CircleShape))
            }
        }
        Action("Got it", true) {
            if (preview) closePreview() else acknowledgeReminder(context, event.key)
        }
    }
}
