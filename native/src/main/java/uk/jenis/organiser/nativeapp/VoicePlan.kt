package uk.jenis.organiser.nativeapp

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

private const val answerGuide = "Yes. No. Cancel."
private const val dayGuide = "Today. Tomorrow. Next Tuesday. A week on Friday. Saturday the twelfth of December."

@Composable
internal fun SpokenPlanButton(label: String, people: List<String>, today: LocalDate, preferEvent: Boolean,
                              add: (SpokenPlan) -> String) {
    if (!onlineSpeechAvailable) return
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> open = granted }
    if (open) SpokenPlanDialog(people, today, preferEvent, add) { open = false }
    Action(label) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) open = true
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
private fun SpokenPlanDialog(people: List<String>, today: LocalDate, preferEvent: Boolean, add: (SpokenPlan) -> String,
                             close: () -> Unit) {
    val context = LocalContext.current
    val save by rememberUpdatedState(add)
    var status by remember { mutableStateOf("Preparing microphone…") }
    var heard by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf<SpokenPlan?>(null) }
    var finished by remember { mutableStateOf(false) }
    val finish = remember { AtomicBoolean() }
    val readBack = remember { ReadBack(context) }
    DisposableEffect(readBack) { onDispose { finish.set(true); readBack.close() } }
    val names = people.filterNot { it == everyone }.joinToString(", ")
    val sentenceGuide = "$names. Swimming on Thursday at half past four. Put the bins out. Dentist a week on Friday."

    fun ask(found: SpokenPlan) {
        plan = found
        when {
            found.needsPerson -> {
                status = "Whose calendar is it for? Say a name, or “${everyone.lowercase()}”."
                readBack.say("Whose calendar is it for?")
            }
            found.needsDate -> {
                status = "What day is it? For example “tomorrow” or “next Tuesday”."
                readBack.say("What day is it?")
            }
            else -> {
                status = "Say “yes” to add it, or “no” to try again."
                readBack.say("${planSummary(found)}. Shall I add it?")
            }
        }
    }
    fun confirm() {
        val chosen = plan?.takeUnless { it.needsPerson || it.needsDate } ?: return
        val outcome = runCatching { save(chosen) }.getOrNull()
        status = outcome ?: "Couldn’t add that. Try the form instead."
        if (outcome != null) readBack.say("Added")
        finish.set(true)
        finished = true
    }
    fun retry() {
        plan = null
        heard = ""
        status = "Listening… say it again"
    }

    LaunchedEffect(Unit) {
        try {
            withContext(Dispatchers.IO) {
                launch { prepareOnlineSpeech() }
                dictate(context, finish, readBack.pending, ready = {
                    withContext(Dispatchers.Main) {
                        status = "Listening… for example “Swimming on Thursday at half four”"
                    }
                }, hearing = { words ->
                    withContext(Dispatchers.Main) { if (words.isNotEmpty() && plan == null) heard = words }
                }) { offline, audio ->
                    val pending = withContext(Dispatchers.Main) { plan }
                    if (pending == null) {
                        withContext(Dispatchers.Main) { status = "Working it out…" }
                        val sentence = transcribeOnline(audio, sampleRate, sentenceGuide)?.trim()?.takeIf { it.isNotEmpty() } ?: offline
                        val found = understandOnline(planInstructions(people, today, preferEvent), sentence)
                            ?.let { spokenPlan(it, people, preferEvent) }
                        withContext(Dispatchers.Main) {
                            heard = sentence
                            if (found == null) {
                                status = "I couldn’t find something to add in that. Say it again."
                                readBack.say("Sorry, I didn't catch that. Say it again.")
                            } else ask(found)
                        }
                    } else if (spokenAnswer(offline) == false) {
                        withContext(Dispatchers.Main) { if (plan != null && !finished) { retry(); readBack.say("OK. Say it again.") } }
                    } else if (pending.needsPerson) {
                        val said = transcribeOnline(audio, sampleRate, "$names. $everyone. Family. Everyone.")?.trim()?.takeIf { it.isNotEmpty() } ?: offline
                        val person = spokenPerson(said, people)
                        withContext(Dispatchers.Main) {
                            val current = plan
                            if (current != null && current.needsPerson && !finished) {
                                if (person == null) readBack.say("Sorry, whose calendar?") else ask(current.copy(person = person))
                            }
                        }
                    } else if (pending.needsDate) {
                        val said = transcribeOnline(audio, sampleRate, dayGuide)?.trim()?.takeIf { it.isNotEmpty() } ?: offline
                        val day = understandOnline(dayInstructions(today), said)?.let { spokenDay(it) }
                        withContext(Dispatchers.Main) {
                            val current = plan
                            if (current != null && current.needsDate && !finished) {
                                if (day == null) readBack.say("Sorry, what day?")
                                else ask(current.copy(date = day.date, time = current.time ?: day.time))
                            }
                        }
                    } else {
                        val answer = spokenAnswer(offline)
                            ?: transcribeOnline(audio, sampleRate, answerGuide)?.let { spokenAnswer(it) }
                        withContext(Dispatchers.Main) {
                            val current = plan
                            if (current != null && !current.needsPerson && !current.needsDate && !finished) when (answer) {
                                true -> confirm()
                                false -> { retry(); readBack.say("OK. Say it again.") }
                                null -> status = "Say “yes” to add it, or “no” to try again."
                            }
                        }
                    }
                }
            }
            if (!finished) status = if (plan == null) "Stopped listening." else "Stopped listening. Tap Add to keep it."
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = "Voice input unavailable. Use the form instead." }
    }
    if (finished) LaunchedEffect(Unit) { delay(3000); close() }

    PlannerDialog("Speak a plan", close) {
        Label(status, 17, muted)
        if (heard.isNotEmpty()) Label("“$heard”", 18)
        plan?.let { found ->
            val colour = personColour(found.person ?: everyone)
            Column(Modifier.fillMaxWidth().background(colour.tint, rowShape).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Caption("${if (found.event) "Calendar" else "To-do"} · ${found.person ?: "Whose calendar?"}", colour.accent)
                Label(found.title, 24, bold = true)
                val clock = found.time?.let { clockTime(it) }
                if (found.event) Label(found.date?.let { dayWithOrdinal(it) + " · " + (clock ?: "All day") }
                    ?: listOfNotNull("What day?", clock).joinToString(" · "), 17)
                if (found.repeat != Repeat.NEVER) Label("Repeats ${found.repeat.spoken}", 17)
            }
            if (!finished && found.needsPerson) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { ColourButton(it, personColour(it), false) { ask(found.copy(person = it)) } }
            } else if (!finished && found.needsDate) ButtonRow {
                Action("Today") { ask(found.copy(date = today)) }
                Action("Tomorrow") { ask(found.copy(date = today.plusDays(1))) }
            }
        }
        ButtonRow {
            if (finished) Action("Close", true, close) else {
                Action("Cancel", onClick = close)
                plan?.let { found ->
                    Action("Try again") { retry() }
                    if (!found.needsPerson && !found.needsDate) Action("Add", true) { confirm() }
                }
            }
        }
    }
}
