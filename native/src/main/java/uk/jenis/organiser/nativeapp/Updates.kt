package uk.jenis.organiser.nativeapp

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val releaseSource = "astanb/organiser"
private const val installerName = "organiser.apk"

internal data class Release(val version: String, val download: String, val size: Long)

internal fun latestRelease(reply: String): Release? = runCatching {
    val release = JSONObject(reply)
    val assets = release.getJSONArray("assets")
    val installer = (0 until assets.length()).map(assets::getJSONObject).first { it.getString("name") == installerName }
    Release(release.getString("tag_name").removePrefix("v"), installer.getString("browser_download_url"), installer.getLong("size"))
}.getOrNull()

internal fun isNewer(candidate: String, installed: String): Boolean {
    fun parts(version: String) = version.split(".").map { it.toIntOrNull() ?: 0 }
    val new = parts(candidate)
    val old = parts(installed)
    for (index in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(index) { 0 } - old.getOrElse(index) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

private fun fetchLatestRelease(): Release? = runCatching {
    val connection = URL("https://api.github.com/repos/$releaseSource/releases/latest").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 6000
        connection.readTimeout = 10000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        check(connection.responseCode == 200) { "Releases answered ${connection.responseCode}" }
        latestRelease(connection.inputStream.bufferedReader().use { it.readText() })
    } finally { connection.disconnect() }
}.onFailure { Log.w("OrganiserUpdates", "Couldn’t read the latest release", it) }.getOrNull()

private fun downloadAndInstall(context: Context, release: Release, progress: (Int) -> Unit) {
    val installer = context.packageManager.packageInstaller
    val settings = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    settings.setAppPackageName(context.packageName)
    settings.setSize(release.size)
    val id = installer.createSession(settings)
    val session = installer.openSession(id)
    try {
        val connection = URL(release.download).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 6000
            connection.readTimeout = 30000
            check(connection.responseCode == 200) { "Download answered ${connection.responseCode}" }
            session.openWrite(installerName, 0, release.size).use { out ->
                connection.inputStream.use { source ->
                    val buffer = ByteArray(1 shl 16)
                    var written = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        written += read
                        progress((written * 100 / release.size).toInt())
                    }
                    check(written == release.size) { "Download stopped early" }
                }
                session.fsync(out)
            }
        } finally { connection.disconnect() }
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
    } catch (failure: Exception) {
        session.abandon()
        throw failure
    } finally { session.close() }
}

internal object Updates {
    var outcome by mutableStateOf("")
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            context.startActivity(Intent(context, TodayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                Updates.outcome = "Tap Install on the next screen."
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updates.outcome = "The update was cancelled."
            else -> {
                Log.w("OrganiserUpdates", "Install failed: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Updates.outcome = "The update couldn’t be installed."
            }
        }
    }
}

@Composable
internal fun UpdateCheck(context: Context, close: () -> Unit) {
    var found by remember { mutableStateOf<Release?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Updates.outcome = "" }

    PlannerDialog("Updates", close) {
        Label("This tablet has version ${BuildConfig.VERSION_NAME}.", 18)
        if (Updates.outcome.isNotEmpty()) Label(Updates.outcome, 16, muted)
        ButtonRow {
            Action("Close", onClick = close)
            val release = found
            if (release == null) Action("Check for updates", true) {
                if (!busy) scope.launch {
                    busy = true
                    Updates.outcome = "Checking…"
                    val latest = withContext(Dispatchers.IO) { fetchLatestRelease() }
                    Updates.outcome = when {
                        latest == null -> "Couldn’t reach the releases page. Check the internet connection."
                        isNewer(latest.version, BuildConfig.VERSION_NAME) -> { found = latest; "Version ${latest.version} is available." }
                        else -> "This is the latest version."
                    }
                    busy = false
                }
            } else Action("Download and install", true) {
                if (!busy) scope.launch {
                    busy = true
                    Updates.outcome = "Downloading… 0%"
                    val failure = withContext(Dispatchers.IO) {
                        var shown = 0
                        runCatching {
                            downloadAndInstall(context.applicationContext, release) { percent ->
                                if (percent != shown) { shown = percent; Updates.outcome = "Downloading… $percent%" }
                            }
                        }.onFailure { Log.w("OrganiserUpdates", "Download failed", it) }.exceptionOrNull()
                    }
                    if (failure != null) Updates.outcome = "The download didn’t finish. Try again."
                    busy = false
                }
            }
        }
    }
}
