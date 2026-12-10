package uk.jenis.organiser.nativeapp

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

private const val logTag = "OrganiserPresence"
internal val sleepDelays = listOf(10, 60, 120, 300, 600, 1800)

internal fun sleepDelayLabel(seconds: Int) = when {
    seconds < 60 -> "$seconds seconds"
    seconds == 60 -> "1 minute"
    else -> "${seconds / 60} minutes"
}

internal object Presence {
    private var prefs: SharedPreferences? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var lastSeen = SystemClock.elapsedRealtime()
    private val microphoneClaims = AtomicInteger()
    @Volatile var listening = false

    var sleeps by mutableStateOf(false)
        private set
    var watchesMovement by mutableStateOf(false)
        private set
    var hearsSound by mutableStateOf(false)
        private set
    var seconds by mutableStateOf(120)
        private set
    var asleep by mutableStateOf(false)
        private set

    val microphoneClaimed get() = microphoneClaims.get() > 0

    fun load(context: Context) {
        val store = context.applicationContext.getSharedPreferences("presence", Context.MODE_PRIVATE)
        sleeps = store.getBoolean("sleeps", false)
        watchesMovement = store.getBoolean("movement", false)
        hearsSound = store.getBoolean("sound", false)
        seconds = store.getInt("seconds", store.getInt("minutes", 2) * 60)
        prefs = store
    }

    fun keep(sleeps: Boolean = this.sleeps, movement: Boolean = watchesMovement, sound: Boolean = hearsSound, seconds: Int = this.seconds) {
        this.sleeps = sleeps
        watchesMovement = movement
        hearsSound = sound
        this.seconds = seconds
        prefs?.edit()?.putBoolean("sleeps", sleeps)?.putBoolean("movement", movement)?.putBoolean("sound", sound)
            ?.putInt("seconds", seconds)?.apply()
        noticed()
    }

    fun noticed() {
        lastSeen = SystemClock.elapsedRealtime()
        if (asleep) main.post { asleep = false }
    }

    private val signs = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private var lastTally = SystemClock.elapsedRealtime()

    fun sensed(sign: String) {
        if (asleep) Log.i(logTag, "Woken by $sign")
        signs.getOrPut(sign) { AtomicInteger() }.incrementAndGet()
        noticed()
    }

    fun settle() {
        if (SystemClock.elapsedRealtime() - lastTally >= 60_000) {
            lastTally = SystemClock.elapsedRealtime()
            Log.i(logTag, "Last minute: " + listOf("movement", "sound").joinToString { "$it ${signs[it]?.getAndSet(0) ?: 0}" } +
                if (asleep) ", asleep" else ", awake")
        }
        asleep = sleeps && SystemClock.elapsedRealtime() - lastSeen >= seconds * 1000L
    }

    suspend fun <T> withMicrophone(use: suspend () -> T): T {
        microphoneClaims.incrementAndGet()
        try {
            var waited = 0
            while (listening && waited < 1000) { delay(20); waited += 20 }
            return use()
        } finally {
            microphoneClaims.decrementAndGet()
        }
    }
}

private class MotionWatch(private val context: Context, private val moved: () -> Unit) {
    private val thread = HandlerThread("presence-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val gate = MotionGate()
    private var camera: CameraDevice? = null
    private var reader: ImageReader? = null
    private var lastLook = 0L

    @SuppressLint("MissingPermission")
    fun start() {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        } ?: manager.cameraIdList.firstOrNull() ?: return
        val traits = manager.getCameraCharacteristics(id)
        val sizes = traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        val size = sizes.filter { it.width >= 160 && it.height >= 120 }.minByOrNull { it.width * it.height } ?: sizes.firstOrNull() ?: return
        val slowest = traits.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.minByOrNull { it.upper * 100 + it.lower }
        val frames = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        reader = frames
        frames.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.elapsedRealtime()
                if (now - lastLook >= 1000) {
                    lastLook = now
                    val plane = image.planes[0]
                    val pixels = plane.buffer
                    val cells = brightnessCells({ x, y -> pixels.get(y * plane.rowStride + x * plane.pixelStride).toInt() and 0xff },
                        image.width, image.height)
                    if (gate.sees(cells)) moved()
                }
            } finally {
                image.close()
            }
        }, handler)
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                camera = device
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(frames.surface)
                    if (slowest != null) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, slowest)
                }
                @Suppress("DEPRECATION")
                device.createCaptureSession(listOf(frames.surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        runCatching { session.setRepeatingRequest(request.build(), null, handler) }
                            .onFailure { Log.w(logTag, "Camera stopped before it could watch", it) }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) { Log.w(logTag, "Camera could not be set up") }
                }, handler)
            }
            override fun onDisconnected(device: CameraDevice) { device.close(); camera = null }
            override fun onError(device: CameraDevice, error: Int) {
                Log.w(logTag, "Camera error $error")
                device.close()
                camera = null
            }
        }, handler)
    }

    fun close() {
        handler.post {
            runCatching { camera?.close() }
            runCatching { reader?.close() }
            thread.quitSafely()
        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun listenForSound(heard: () -> Unit) = withContext(Dispatchers.IO) {
    val rate = 16_000
    val smallest = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    if (smallest <= 0) return@withContext
    val chunk = ShortArray(1600)
    while (isActive) {
        if (Presence.microphoneClaimed) { delay(300); continue }
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest, chunk.size * 4))
        val gate = SoundGate()
        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) { delay(5000); continue }
            Presence.listening = true
            var settling = 10
            while (isActive && !Presence.microphoneClaimed) {
                val count = recorder.read(chunk, 0, chunk.size)
                if (count <= 0) break
                val loud = gate.hears(chunk, count)
                if (settling > 0) settling-- else if (loud) heard()
            }
        } catch (failure: RuntimeException) {
            Log.w(logTag, "Microphone unavailable for waking the screen", failure)
            delay(5000)
        } finally {
            Presence.listening = false
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
}

@Composable
internal fun ScreenSleep(activity: Activity) {
    val owner = activity as LifecycleOwner
    val asleep = Presence.asleep
    LaunchedEffect(Presence.sleeps) {
        if (Presence.sleeps) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Presence.noticed()
            while (true) { delay(1000); Presence.settle() }
        } else Presence.settle()
    }
    val mayWatch = Presence.sleeps && Presence.watchesMovement &&
        activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(mayWatch) {
        if (mayWatch) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val watch = MotionWatch(activity.applicationContext) { Presence.sensed("movement") }
            try {
                runCatching { watch.start() }.onFailure { Log.w(logTag, "Camera unavailable for waking the screen", it) }
                awaitCancellation()
            } finally {
                watch.close()
            }
        }
    }
    val mayListen = Presence.sleeps && Presence.hearsSound &&
        activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(mayListen) {
        if (mayListen) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { listenForSound { Presence.sensed("sound") } }
    }
    val darkness by animateFloatAsState(if (asleep) 1f else 0f, tween(2000, easing = LinearEasing), label = "screen sleep")
    val fullyDark = asleep && darkness == 1f
    DisposableEffect(fullyDark) {
        val layout = activity.window.attributes
        layout.screenBrightness = if (fullyDark) 0f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        activity.window.attributes = layout
        onDispose { }
    }
    if (darkness > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = darkness }.background(Color.Black)
        .then(if (asleep) Modifier.pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent(); Presence.noticed() } }
        } else Modifier))
}

@Composable
internal fun ScreenSleepSettings(activity: Activity, close: () -> Unit) {
    var refused by remember { mutableStateOf("") }
    var choosingDelay by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Presence.keep(movement = true) else refused = "Allow the camera in app settings to wake on movement."
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Presence.keep(sound = true) else refused = "Allow the microphone in app settings to wake on sound."
    }
    fun allowed(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    PlannerDialog("Screen sleep", close) {
        Label("The screen goes dark when nobody is about and wakes when it notices someone. A tap always wakes it.", 16, muted)
        Action(if (Presence.sleeps) "✓ Sleep when nobody is about" else "Sleep when nobody is about", Presence.sleeps) {
            Presence.keep(sleeps = !Presence.sleeps)
        }
        if (Presence.sleeps) {
            Caption("Wake and stay awake on")
            Action(if (Presence.watchesMovement) "✓ Movement, using the camera" else "Movement, using the camera", Presence.watchesMovement) {
                refused = ""
                when {
                    Presence.watchesMovement -> Presence.keep(movement = false)
                    allowed(Manifest.permission.CAMERA) -> Presence.keep(movement = true)
                    else -> camera.launch(Manifest.permission.CAMERA)
                }
            }
            Action(if (Presence.hearsSound) "✓ Sound, using the microphone" else "Sound, using the microphone", Presence.hearsSound) {
                refused = ""
                when {
                    Presence.hearsSound -> Presence.keep(sound = false)
                    allowed(Manifest.permission.RECORD_AUDIO) -> Presence.keep(sound = true)
                    else -> microphone.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            Label("Pictures and sound are only checked for change on this tablet. Nothing is saved or sent.", 16, muted)
            Caption("Sleep after")
            Dropdown(sleepDelays.map(::sleepDelayLabel), sleepDelays.indexOf(Presence.seconds).coerceAtLeast(0),
                choosingDelay, { choosingDelay = !choosingDelay }) { Presence.keep(seconds = sleepDelays[it]); choosingDelay = false }
        }
        if (refused.isNotEmpty()) Label(refused, 16, danger)
        ButtonRow { Action("Done", true, close) }
    }
}
