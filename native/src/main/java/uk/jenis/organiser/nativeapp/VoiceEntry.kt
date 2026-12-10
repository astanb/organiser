package uk.jenis.organiser.nativeapp

import android.Manifest
import android.content.Context
import android.util.Log
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioAttributes
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.*
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal const val sampleRate = 16000
private const val quietLimit = sampleRate * 30
private const val captureBufferBytes = sampleRate * 2 * 4
private const val leadInChunks = 8
private const val utteranceChunks = 300
private const val sessionLimit = sampleRate * 180

internal object VoiceModel {
    private var loaded: Model? = null

    @Synchronized
    fun get(context: Context): Model = loaded
        ?: Model(StorageService.sync(context.applicationContext, "vosk-model-small-en-us-0.15", "shopping-voice")).also {
            rehearse(it)
            loaded = it
        }

    private fun rehearse(model: Model) = Recognizer(model, sampleRate.toFloat()).use { prime(it) }
}

private val shortUnit = Regex("(?<=[0-9½¼¾])(kg|ml|g)\\b")

private fun spokenForm(item: String) = shortUnit.replace(item) {
    when (it.value) { "kg" -> " kilograms"; "ml" -> " millilitres"; else -> " grams" }
}

internal class ReadBack(private val context: Context) {
    val pending = AtomicInteger()
    private var ready = false
    private val speech = TextToSpeech(context.applicationContext) { status -> ready = status == TextToSpeech.SUCCESS }

    init {
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) { pending.decrementAndGet() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { pending.decrementAndGet() }
        })
    }

    private val queue = Executors.newSingleThreadExecutor()

    fun say(words: String) {
        pending.incrementAndGet()
        queue.execute {
            try {
                val voice = voiceForNextPhrase(context)
                val audio = if (onlineSpeechAvailable) faithfulSpeech(words, voice) else null
                Log.i("OrganiserSpeech", "Read back in ${voice.label}: ${if (audio == null) "fell back to tablet voice" else "played"}")
                if (audio != null) playSpoken(audio) else sayOffline(words)
            } finally { pending.decrementAndGet() }
        }
    }

    private fun sayOffline(words: String) {
        if (!ready) return
        speech.language = Locale.UK
        pending.incrementAndGet()
        if (speech.speak(words, TextToSpeech.QUEUE_ADD, null, words) != TextToSpeech.SUCCESS) pending.decrementAndGet()
    }

    fun close() { queue.shutdownNow(); speech.shutdown() }
}

@Composable
internal fun VoiceEntry(report: (String) -> Unit, undo: () -> String?, onItems: (List<String>) -> Unit) {
    val context = LocalContext.current
    val lifecycle = (context as LifecycleOwner).lifecycle
    val accept by rememberUpdatedState(onItems)
    val undoLast by rememberUpdatedState(undo)
    var active by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val announce by rememberUpdatedState(report)
    LaunchedEffect(status) { announce(status) }
    val finish = remember { AtomicBoolean() }
    val readBack = remember { ReadBack(context) }
    DisposableEffect(readBack) { onDispose { readBack.close() } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) active = true else status = "Allow microphone access to dictate items."
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { VoiceModel.get(context) } } }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { active = false; status = "" }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (active) LaunchedEffect(Unit) {
        finish.set(false)
        status = "Preparing microphone…"
        var added = 0
        try {
            withContext(Dispatchers.IO) {
                if (onlineSpeechAvailable) launch { prepareOnlineSpeech() }
                dictate(context, finish, readBack.pending, ready = {
                    withContext(Dispatchers.Main) { listening = true; status = "Listening… say each item, then pause. Say “delete” or “stop”" }
                }, hearing = { words ->
                    withContext(Dispatchers.Main) { if (words.isNotEmpty()) status = "Hearing: $words" }
                }) { offline, audio ->
                    val command = dictation(offline)
                    val words = if (!onlineSpeechAvailable || command.items.isEmpty()) offline
                        else transcribeOnline(audio, sampleRate)?.let { spokenWords(it, offline) } ?: offline
                    val (items, stop, undoing) = dictation(words)
                    if (stop) finish.set(true)
                    withContext(Dispatchers.Main) {
                        if (undoing) {
                            val removed = undoLast()
                            status = if (removed == null) "Nothing to remove" else "Removed $removed"
                            readBack.say(if (removed == null) "Nothing to remove" else "Removed ${spokenForm(removed)}")
                        }
                        if (items.isNotEmpty()) {
                            accept(items)
                            added += items.size
                            status = "Added ${items.joinToString(", ")}"
                            readBack.say(items.joinToString(", ") { spokenForm(it) })
                        }
                    }
                }
            }
            status = if (added == 0) "No items heard. Try again." else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = "Voice input unavailable. Try again or type the item." }
        finally { listening = false; active = false }
    }
    Action(if (listening) "Stop listening" else "Speak items", selected = active) {
        when {
            listening -> finish.set(true)
            active -> Unit
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> active = true
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

private fun prime(recognizer: Recognizer) {
    val noise = java.util.Random(1)
    val chunk = ShortArray(1600)
    repeat(8) {
        for (index in chunk.indices) chunk[index] = (noise.nextGaussian() * 900).toInt().toShort()
        recognizer.acceptWaveForm(chunk, chunk.size)
    }
    recognizer.reset()
}

@SuppressLint("MissingPermission") // VoiceEntry checks permission before starting capture.
internal suspend fun dictate(context: Context, finish: AtomicBoolean, speaking: AtomicInteger, ready: suspend () -> Unit,
                            hearing: suspend (String) -> Unit, heard: suspend (String, ShortArray) -> Unit) =
    Presence.withMicrophone { record(context, finish, speaking, ready, hearing, heard) }

private suspend fun record(context: Context, finish: AtomicBoolean, speaking: AtomicInteger, ready: suspend () -> Unit,
                           hearing: suspend (String) -> Unit, heard: suspend (String, ShortArray) -> Unit) {
    val model = VoiceModel.get(context)
    currentCoroutineContext().ensureActive()
    Recognizer(model, sampleRate.toFloat()).use { recognizer ->
        val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        require(min > 0)
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, captureBufferBytes))
        try {
            currentCoroutineContext().ensureActive()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            ready()
            prime(recognizer)
            val chunk = ShortArray(1600)
            var samples = 0
            var quiet = 0
            var partial = ""
            var echo = 0
            val utterance = ArrayDeque<ShortArray>()
            fun spoken(): ShortArray {
                val audio = ShortArray(utterance.sumOf { it.size })
                var offset = 0
                utterance.forEach { part -> part.copyInto(audio, offset); offset += part.size }
                utterance.clear()
                return audio
            }
            while (samples < sessionLimit && quiet < quietLimit && !finish.get()) {
                currentCoroutineContext().ensureActive()
                val count = recorder.read(chunk, 0, chunk.size)
                check(count > 0)
                Presence.noticed()
                samples += count
                if (speaking.get() > 0) { echo = sampleRate / 2; utterance.clear(); continue }
                if (echo > 0) {
                    echo -= count
                    if (echo <= 0) recognizer.reset()
                    continue
                }
                utterance.addLast(chunk.copyOf(count))
                if (utterance.size > (if (partial.isEmpty()) leadInChunks else utteranceChunks)) utterance.removeFirst()
                if (recognizer.acceptWaveForm(chunk, count)) {
                    val words = JSONObject(recognizer.result).optString("text").trim()
                    if (words.isNotEmpty()) heard(words, spoken())
                    partial = ""
                    quiet = 0
                } else {
                    val current = JSONObject(recognizer.partialResult).optString("partial").trim()
                    if (current.isEmpty()) quiet += count else quiet = 0
                    if (current != partial) { partial = current; hearing(current) }
                }
            }
            val words = JSONObject(recognizer.finalResult).optString("text").trim()
            if (words.isNotEmpty()) heard(words, spoken())
        } finally { recorder.release() }
    }
}
