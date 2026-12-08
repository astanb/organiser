package uk.jenis.organiser.nativeapp

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

private const val answerGuide = "Yes. No. Cancel."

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
    val names = people.filterNot { it == "Family" }.joinToString(", ")
    val sentenceGuide = "$names. Swimming on Thursday at half past four. Put the bins out. Dentist a week on Friday."

    fun confirm() {
        val chosen = plan ?: return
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
                        status = "Listening… for example “Bella has swimming on Thursday at half four”"
                    }
                }, hearing = { words ->
                    withContext(Dispatchers.Main) { if (words.isNotEmpty() && plan == null) heard = words }
                }) { offline, audio ->
                    val pending = withContext(Dispatchers.Main) { plan }
                    if (pending == null) {
                        withContext(Dispatchers.Main) { status = "Working it out…" }
                        val sentence = transcribeOnline(audio, sampleRate, sentenceGuide)?.trim()?.takeIf { it.isNotEmpty() } ?: offline
                        val found = understandOnline(planInstructions(people, today, preferEvent), sentence)
                            ?.let { spokenPlan(it, people, today) }
                        withContext(Dispatchers.Main) {
                            heard = sentence
                            if (found == null) {
                                status = "I couldn’t find something to add in that. Say it again."
                                readBack.say("Sorry, I didn't catch that. Say it again.")
                            } else {
                                plan = found
                                status = "Say “yes” to add it, or “no” to try again."
                                readBack.say("${planSummary(found)}. Shall I add it?")
                            }
                        }
                    } else {
                        val answer = spokenAnswer(offline)
                            ?: transcribeOnline(audio, sampleRate, answerGuide)?.let { spokenAnswer(it) }
                        withContext(Dispatchers.Main) {
                            if (plan != null && !finished) when (answer) {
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
            val colour = personColour(found.person)
            Column(Modifier.fillMaxWidth().background(colour.tint, rowShape).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Caption("${if (found.event) "Calendar" else "To-do"} · ${found.person}", colour.accent)
                Label(found.title, 24, bold = true)
                found.date?.let { date ->
                    Label(dayWithOrdinal(date) + (found.time?.let { " · ${clockTime(it)}" } ?: " · All day"), 17)
                }
            }
        }
        ButtonRow {
            if (finished) Action("Close", true, close) else {
                Action("Cancel", onClick = close)
                if (plan != null) {
                    Action("Try again") { retry() }
                    Action("Add", true) { confirm() }
                }
            }
        }
    }
}
