package uk.jenis.organiser.nativeapp

import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal fun Window.hidePlannerBars() {
    val controller = WindowCompat.getInsetsController(this, decorView)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
}

private class Overlay(val dismiss: State<() -> Unit>, val content: State<@Composable () -> Unit>,
                      val locals: CompositionLocalContext)

private val LocalOverlays = staticCompositionLocalOf<SnapshotStateList<Overlay>> { error("PlannerOverlays is missing") }
private val scrim = Color(0x73000000)

@Composable
internal fun PlannerOverlays(content: @Composable () -> Unit) {
    val overlays = remember { mutableStateListOf<Overlay>() }
    CompositionLocalProvider(LocalOverlays provides overlays) {
        Box(Modifier.fillMaxSize()) {
            content()
            overlays.forEach { overlay ->
                key(overlay) {
                    BackHandler { overlay.dismiss.value() }
                    Box(Modifier.fillMaxSize().background(scrim)
                        .pointerInput(overlay) { detectTapGestures { overlay.dismiss.value() } }.padding(24.dp),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                            CompositionLocalProvider(overlay.locals) { overlay.content.value() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlannerWindow(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val overlays = LocalOverlays.current
    val dismiss = rememberUpdatedState(onDismissRequest)
    val body = rememberUpdatedState(content)
    val locals = currentCompositionLocalContext
    DisposableEffect(overlays) {
        val overlay = Overlay(dismiss, body, locals)
        overlays.add(overlay)
        onDispose { overlays.remove(overlay) }
    }
}
