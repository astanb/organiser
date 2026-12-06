package uk.jenis.organiser.nativeapp

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private const val hour = 3_600_000L

private data class Forecast(val date: LocalDate, val code: Int, val conditions: String, val high: Int, val low: Int, val rain: Int?)
private fun forecastDays(json: String, day: LocalDate): List<Forecast> {
    val daily = JSONObject(json).getJSONObject("daily")
    val dates = daily.getJSONArray("time")
    return buildList {
        for (i in 0 until dates.length()) {
            val date = LocalDate.parse(dates.getString(i))
            if (date < day) continue
            val code = daily.getJSONArray("weather_code").optInt(i, -1)
            val conditions = when (code) {
                0 -> "Clear skies"
                1 -> "Mostly clear"
                2 -> "Partly cloudy"
                3 -> "Overcast"
                45, 48 -> "Fog"
                51, 53, 55 -> "Drizzle"
                56, 57 -> "Freezing drizzle"
                61, 63, 65 -> "Rain"
                66, 67 -> "Freezing rain"
                71, 73, 75, 77 -> "Snow"
                80, 81, 82 -> "Rain showers"
                85, 86 -> "Snow showers"
                95, 96, 99 -> "Thunderstorms"
                else -> "Forecast"
            }
            val rain = daily.getJSONArray("precipitation_probability_max")
            add(Forecast(date, code, conditions, daily.getJSONArray("temperature_2m_max").getDouble(i).roundToInt(),
                daily.getJSONArray("temperature_2m_min").getDouble(i).roundToInt(), if (rain.isNull(i)) null else rain.getInt(i)))
        }
    }.take(3)
}

private fun fetchWeather(): String {
    val fields = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=50.83&longitude=-0.14&daily=$fields&timezone=auto&forecast_days=4")
    val connection = url.openConnection() as HttpURLConnection
    connection.connectTimeout = 8000
    connection.readTimeout = 8000
    return try { connection.inputStream.bufferedReader().use { it.readText() } }
    finally { connection.disconnect() }
}

@Composable
internal fun WeatherPanel(activity: Activity, day: LocalDate) {
    val prefs = remember { activity.getSharedPreferences("weather", Context.MODE_PRIVATE) }
    var days by remember(day) { mutableStateOf(emptyList<Forecast>()) }
    var status by remember { mutableStateOf("Loading forecast…") }
    var retry by remember { mutableIntStateOf(0) }
    val uri = LocalUriHandler.current
    LaunchedEffect(day, retry) {
        (activity as LifecycleOwner).repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val cached = prefs.getString("daily", null)
                days = cached?.let { runCatching { forecastDays(it, day) }.getOrNull() }.orEmpty()
                val age = System.currentTimeMillis() - prefs.getLong("updated", 0)
                if (days.isEmpty() || age !in 0 until hour) {
                    status = if (days.isEmpty()) "Loading forecast…" else "Updating…"
                    try {
                        val json = withContext(Dispatchers.IO) { fetchWeather() }
                        val fresh = forecastDays(json, day)
                        check(fresh.isNotEmpty())
                        prefs.edit().putString("daily", json)
                            .putLong("updated", System.currentTimeMillis()).apply()
                        days = fresh
                        status = ""
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { status = if (days.isEmpty()) "Forecast unavailable" else "Showing saved forecast" }
                } else status = ""
                delay(if (status.isEmpty()) hour else 5 * 60_000L)
            }
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xffe0eeeb), Color(0xfffaf4e5))), shape)
        .border(1.5.dp, Color(0xff819e94), shape).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Label("Weather · Brighton & Hove", 22, bold = true)
            if (status.isNotEmpty()) Label(status, 15)
            if (status == "Forecast unavailable" || status == "Showing saved forecast") Action("Retry") { retry++ }
            Box(Modifier.clickable { uri.openUri("https://open-meteo.com/") }) { Label("Open-Meteo", 14) }
        }
        if (days.isNotEmpty()) {
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0xffb3c7bd)))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tileWidth = (maxWidth / days.size).coerceAtLeast(215.dp)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    days.forEach { forecast ->
                        Row(Modifier.width(tileWidth).padding(vertical = 3.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            WeatherIcon(forecast.code)
                            Column {
                                val label = when (forecast.date) {
                                    day -> "Today"
                                    day.plusDays(1) -> "Tomorrow"
                                    else -> forecast.date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
                                }
                                Label("$label · ${forecast.conditions}", 18, bold = true)
                                Label("High ${forecast.high}°C · Low ${forecast.low}°C" +
                                    (forecast.rain?.let { " · $it% rain" } ?: ""), 16)
                            }
                        }
                    }
                }
            }
        }
    }
}
