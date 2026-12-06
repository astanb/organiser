package uk.jenis.organiser.nativeapp

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp

internal enum class ReminderSound(val label: String, val channel: String, val resource: String) {
    CHIME("Chime", "calendar-chime", "reminder_chime"),
    BELL("Soft bell", "calendar-bell", "reminder_bell"),
    MARIMBA("Marimba", "calendar-marimba", "reminder_marimba");

    fun uri(context: Context): Uri = Uri.parse("android.resource://${context.packageName}/raw/$resource")

    companion object {
        fun chosen(context: Context): ReminderSound? {
            val saved = context.getSharedPreferences("reminders", Context.MODE_PRIVATE).getString("sound", null)
            return entries.find { it.name == saved }
        }
    }
}

internal val reminderAudio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

@Composable
internal fun ReminderSoundPicker(context: Context, close: () -> Unit) {
    var selection by rememberSaveable { mutableStateOf(ReminderSound.chosen(context) ?: ReminderSound.CHIME) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var error by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { player?.release() } }

    PlannerDialog("Reminder sound", close) {
        Label("Tap a sound to hear it.", 16)
        ReminderSound.entries.forEach { sound ->
            Action(sound.label, selection == sound) {
                selection = sound
                player?.release()
                val next = MediaPlayer()
                player = next
                error = false
                try {
                    next.setAudioAttributes(reminderAudio)
                    next.setDataSource(context, sound.uri(context))
                    next.setOnCompletionListener {
                        if (player === it) { player = null; it.release() }
                    }
                    next.prepare()
                    next.start()
                } catch (failure: Exception) {
                    next.release()
                    player = null
                    error = true
                }
            }
        }
        if (error) Label("Couldn’t play the preview.", 16)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Cancel", onClick = close)
            Action("Use sound", true) {
                context.getSharedPreferences("reminders", Context.MODE_PRIVATE).edit()
                    .putString("sound", selection.name).apply()
                close()
            }
        }
    }
}
