package uk.jenis.organiser.nativeapp

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import java.util.concurrent.Executors

internal enum class SpokenVoice(val label: String) {
    TROY("Troy"), DANIEL("Daniel"), AUSTIN("Austin"), HANNAH("Hannah"), DIANA("Diana"), AUTUMN("Autumn");

    val id = name.lowercase()
}

private const val anyVoice = "ANY"

private fun savedVoice(context: Context) =
    context.getSharedPreferences("speech", Context.MODE_PRIVATE).getString("voice", SpokenVoice.TROY.name)

internal fun voiceForNextPhrase(context: Context): SpokenVoice =
    SpokenVoice.entries.find { it.name == savedVoice(context) } ?: SpokenVoice.entries.random()

internal fun playSpoken(audio: SpokenAudio) {
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(audio.sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(audio.samples.size).build()
    try {
        track.write(audio.samples, 0, audio.samples.size)
        track.play()
        Thread.sleep(audio.samples.size / 2 * 1000L / audio.sampleRate + 150)
    } finally { track.release() }
}

@Composable
internal fun SpokenVoicePicker(context: Context, close: () -> Unit) {
    var selection by rememberSaveable { mutableStateOf(savedVoice(context) ?: anyVoice) }
    var failed by remember { mutableStateOf(false) }
    val previews = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(previews) { onDispose { previews.shutdownNow() } }

    PlannerDialog("Shopping voice", close) {
        Label("Tap a voice to hear it read an item back.", 16, muted)
        SpokenVoice.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { voice ->
                    Action(voice.label, selection == voice.name) {
                        selection = voice.name
                        failed = false
                        previews.execute {
                            val audio = speakOnline("Added 2 litres of milk", voice)
                            if (audio == null) failed = true else runCatching { playSpoken(audio) }
                        }
                    }
                }
            }
        }
        Action("Different voice each time", selection == anyVoice) { selection = anyVoice }
        if (failed) Label("Couldn’t play the preview.", 16, danger)
        ButtonRow {
            Action("Cancel", onClick = close)
            Action("Use voice", true) {
                context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putString("voice", selection).apply()
                close()
            }
        }
    }
}
