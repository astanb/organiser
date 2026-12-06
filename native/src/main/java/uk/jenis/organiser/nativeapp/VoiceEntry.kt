package uk.jenis.organiser.nativeapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun VoiceEntry(onWords: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = (context as LifecycleOwner).lifecycle
    val accept by rememberUpdatedState(onWords)
    var active by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val finish = remember { AtomicBoolean() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) active = true else status = "Allow microphone access to dictate an item."
    }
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
        try {
            val text = withContext(Dispatchers.IO) {
                dictate(context, finish) {
                    withContext(Dispatchers.Main) { listening = true; status = "Listening for one item…" }
                }
            }
            if (text.isBlank()) status = "No words heard. Try again."
            else { accept(text); status = "" }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = "Voice input unavailable. Try again or type the item." }
        finally { listening = false; active = false }
    }
    Action(if (listening) "Finish speaking" else "Speak item", selected = active) {
        when {
            listening -> finish.set(true)
            active -> Unit
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> active = true
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    if (status.isNotEmpty()) Label(status, 16)
}

@SuppressLint("MissingPermission") // VoiceEntry checks permission before starting capture.
private suspend fun dictate(context: Context, finish: AtomicBoolean, ready: suspend () -> Unit): String {
    val path = StorageService.sync(context, "vosk-model-small-en-us-0.15", "shopping-voice")
    currentCoroutineContext().ensureActive()
    Model(path).use { model ->
        Recognizer(model, 16000f).use { recognizer ->
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            require(min > 0)
            val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
            try {
                currentCoroutineContext().ensureActive()
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                ready()
                val chunk = ShortArray(1600)
                var samples = 0
                while (samples < 16000 * 12 && !finish.get()) {
                    currentCoroutineContext().ensureActive()
                    val count = recorder.read(chunk, 0, chunk.size)
                    check(count > 0)
                    samples += count
                    if (recognizer.acceptWaveForm(chunk, count)) {
                        val words = JSONObject(recognizer.result).optString("text").trim()
                        if (words.isNotEmpty()) return words
                    }
                }
                return JSONObject(recognizer.finalResult).optString("text").trim()
            } finally { recorder.release() }
        }
    }
}
