package uk.jenis.organiser.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

internal data class Place(val name: String, val latitude: Double, val longitude: Double) {
    val cacheKey = "$latitude,$longitude"
}

private val originalPeople = listOf("Jeni", "Alex", "Bella", "Remy")
private val originalPlace = Place("Brighton & Hove", 50.83, -0.14)

internal object Household {
    private var prefs: SharedPreferences? = null

    var people by mutableStateOf(emptyList<String>())
        private set
    var place by mutableStateOf<Place?>(null)
        private set
    var speechKey by mutableStateOf(BuildConfig.GROQ_API_KEY)
        private set
    var newlyInstalled = false
        private set

    @Synchronized
    fun load(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val store = app.getSharedPreferences("household", Context.MODE_PRIVATE)
        if (!store.contains("people")) {
            val alreadyInUse = app.getSharedPreferences("today", Context.MODE_PRIVATE).contains("household") ||
                app.getSharedPreferences("personColours", Context.MODE_PRIVATE).all.isNotEmpty()
            newlyInstalled = !alreadyInUse
            val edit = store.edit().putString("people", JSONArray(if (alreadyInUse) originalPeople else emptyList<String>()).toString())
            if (alreadyInUse) edit.putString("placeName", originalPlace.name)
                .putString("placeLatitude", originalPlace.latitude.toString()).putString("placeLongitude", originalPlace.longitude.toString())
            edit.commit()
        }
        val names = JSONArray(store.getString("people", "[]"))
        people = List(names.length()) { names.getString(it) }
        place = store.getString("placeName", null)?.let { name ->
            Place(name, store.getString("placeLatitude", "0")!!.toDouble(), store.getString("placeLongitude", "0")!!.toDouble())
        }
        speechKey = store.getString("speechKey", null) ?: BuildConfig.GROQ_API_KEY
        prefs = store
    }

    fun keepPeople(names: List<String>) {
        people = names
        prefs?.edit()?.putString("people", JSONArray(names).toString())?.apply()
    }

    fun keepPlace(chosen: Place) {
        place = chosen
        prefs?.edit()?.putString("placeName", chosen.name)?.putString("placeLatitude", chosen.latitude.toString())
            ?.putString("placeLongitude", chosen.longitude.toString())?.apply()
    }

    fun keepSpeechKey(key: String) {
        speechKey = key.ifEmpty { BuildConfig.GROQ_API_KEY }
        prefs?.edit()?.apply { if (key.isEmpty()) remove("speechKey") else putString("speechKey", key) }?.apply()
    }
}

internal const val everyone = "General"
private const val earlierNameForEveryone = "Family"

internal fun currentName(person: String) = if (person.equals(earlierNameForEveryone, ignoreCase = true)) everyone else person

internal val householdPeople get() = listOf(everyone) + Household.people
