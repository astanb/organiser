package uk.jenis.organiser.nativeapp

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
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
import java.time.ZoneId

private val leads = listOf(0, 15, 30, 60, 120)
private fun leadLabel(minutes: Int) = when (minutes) {
    0 -> "No reminder before the event"
    60 -> "1 hour before"
    120 -> "2 hours before"
    else -> "$minutes minutes before"
}

private val eveningHours = (15..21).toList()
private fun eveningLabel(hour: Int) = "At ${hour - 12}pm"

private val quietHours = listOf(0) + (5..11)
private fun quietLabel(hour: Int) = if (hour == 0) "No quiet time" else "Quiet until ${hour}am"

private enum class Quietened(val label: String, val tone: Boolean, val voice: Boolean) {
    VOICE("Hold the voice and webhooks", false, true),
    TONE("Hold the tone", true, false),
    BOTH("Hold both", true, true)
}

internal fun reminderSummary(rules: ReminderRules): String {
    val sounds = listOfNotNull("tone".takeIf { rules.tone }, "voice".takeIf { rules.voice },
        "${rules.webhooks.size} webhook${if (rules.webhooks.size == 1) "" else "s"}".takeIf { rules.webhooks.isNotEmpty() })
    return if (sounds.isEmpty()) "Shown on screen only" else "Timing, quiet hours and ${sounds.joinToString(", ")}"
}

@Composable
internal fun ReminderSettings(context: Context, close: () -> Unit) {
    var rules by remember { mutableStateOf(ReminderRules.load(context)) }
    var open by remember { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun keep(changed: ReminderRules) { rules = changed; changed.keep(context); refreshReminders(context) }
    fun toggle(name: String) { open = if (open == name) "" else name }
    fun tick(on: Boolean, text: String) = if (on) "✓ $text" else text

    PlannerDialog("Reminders", close) {
        Caption("When")
        Action(tick(rules.eveningBefore, "The evening before"), rules.eveningBefore) { keep(rules.copy(eveningBefore = !rules.eveningBefore)) }
        if (rules.eveningBefore) Dropdown(eveningHours.map(::eveningLabel), eveningHours.indexOf(rules.eveningHour).coerceAtLeast(0), open == "evening", { toggle("evening") }) {
            keep(rules.copy(eveningHour = eveningHours[it])); open = ""
        }
        Dropdown(leads.map(::leadLabel), leads.indexOf(rules.minutesBefore).coerceAtLeast(0), open == "lead", { toggle("lead") }) {
            keep(rules.copy(minutesBefore = leads[it])); open = ""
        }
        Caption("On this tablet")
        Action(tick(rules.tone, "Play the reminder tone"), rules.tone) { keep(rules.copy(tone = !rules.tone)) }
        Action(tick(rules.voice, "Read the reminder aloud"), rules.voice) { keep(rules.copy(voice = !rules.voice)) }
        Caption("Quiet time, Monday to Friday")
        Dropdown(quietHours.map(::quietLabel), quietHours.indexOf(rules.weekdayQuietUntil).coerceAtLeast(0), open == "weekday", { toggle("weekday") }) {
            keep(rules.copy(weekdayQuietUntil = quietHours[it])); open = ""
        }
        Caption("Quiet time, Saturday and Sunday")
        Dropdown(quietHours.map(::quietLabel), quietHours.indexOf(rules.weekendQuietUntil).coerceAtLeast(0), open == "weekend", { toggle("weekend") }) {
            keep(rules.copy(weekendQuietUntil = quietHours[it])); open = ""
        }
        if (rules.weekdayQuietUntil > 0 || rules.weekendQuietUntil > 0) {
            Caption("During quiet time")
            val held = Quietened.entries.find { it.tone == rules.quietTone && it.voice == rules.quietVoice } ?: Quietened.VOICE
            Dropdown(Quietened.entries.map { it.label }, held.ordinal, open == "held", { toggle("held") }) {
                keep(rules.copy(quietTone = Quietened.entries[it].tone, quietVoice = Quietened.entries[it].voice)); open = ""
            }
            Label("The reminder still shows on screen. Whatever is held plays when quiet time ends, unless the event has started.", 16, muted)
        }
        Caption("Webhooks")
        Label("Each reminder is also posted as JSON to these addresses, for example a Node-RED flow that makes a speaker say it.", 16, muted)
        rules.webhooks.forEach { saved ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Label(saved, 16, modifier = Modifier.weight(1f), lines = 2)
                DangerAction("Remove") { keep(rules.copy(webhooks = rules.webhooks - saved)); status = "" }
            }
        }
        Field("Address, starting http:// or https://", address, plain = true) { address = it; status = "" }
        if (status.isNotEmpty()) Label(status, 16, muted)
        ButtonRow {
            if (rules.webhooks.isNotEmpty()) Action("Send test") {
                val now = System.currentTimeMillis()
                val message = spokenReminder("Calendar reminder test", now + 3_600_000L, now, ZoneId.systemDefault())
                val body = reminderPayload(message, "Calendar reminder test", everyone, now + 3_600_000L, "test", now, ZoneId.systemDefault())
                status = "Sending…"
                scope.launch {
                    val received = withContext(Dispatchers.IO) { rules.webhooks.count { postToWebhook(it, body) } }
                    status = "$received of ${rules.webhooks.size} received the test."
                }
            }
            Action("Add address") {
                val entered = address.trim()
                when {
                    !isWebhookAddress(entered) -> status = "Enter a full address starting http:// or https://"
                    entered in rules.webhooks -> status = "That address is already listed."
                    else -> { keep(rules.copy(webhooks = rules.webhooks + entered)); address = ""; status = "" }
                }
            }
            Action("Done", true, close)
        }
    }
}
