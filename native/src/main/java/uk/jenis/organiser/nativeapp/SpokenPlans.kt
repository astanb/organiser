package uk.jenis.organiser.nativeapp

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class SpokenPlan(val event: Boolean, val person: String, val title: String, val date: LocalDate?, val time: LocalTime?)

private val promptDay = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd", Locale.UK)
private val spokenWeekday = DateTimeFormatter.ofPattern("EEEE", Locale.UK)
private val spokenMonth = DateTimeFormatter.ofPattern("MMMM", Locale.UK)

internal fun planInstructions(people: List<String>, today: LocalDate, preferEvent: Boolean): String {
    val names = people.filterNot { it == "Family" }.joinToString(", ")
    val fallback = if (preferEvent) "event" else "to-do"
    return "You turn one spoken sentence into an entry for a family organiser. Today is ${today.format(promptDay)}. " +
        "People: $names. The sentence was transcribed from speech, so a name may be spelled differently " +
        "(for example Jenny for Jeni); always use the closest-sounding person's exact spelling. Reply with one JSON object only, with these keys: \"kind\" (\"event\", \"todo\" or \"unclear\"), " +
        "\"person\" (one of the people, or \"Family\" when nobody or everybody is named), " +
        "\"title\" (a short title in sentence case, without the person, date or time), " +
        "\"date\" (\"YYYY-MM-DD\" or null), \"time\" (24-hour \"HH:MM\" or null). " +
        "An event happens on a date; a to-do is a job with no date. If the sentence gives a date or a time it is an event, " +
        "and a time with no date means today. British English: \"half four\" is 16:30, and \"a week on Friday\" is seven days " +
        "after the coming Friday. A time with no am or pm means the usual waking-hours time. " +
        "If it is unclear whether it is an event or a to-do, choose $fallback. " +
        "If the sentence is not asking to add something, kind is \"unclear\"."
}

private fun nameSound(name: String) = name.lowercase().filter { it.isLetter() }
    .replace(Regex("(ie|ey|ee|y)$"), "i").replace(Regex("(.)\\1"), "$1")

internal fun spokenPlan(reply: String, people: List<String>, today: LocalDate): SpokenPlan? = runCatching {
    val fields = JSONObject(reply)
    val kind = fields.optString("kind")
    val title = fields.optString("title").trim()
    if (kind !in setOf("event", "todo") || title.isEmpty()) return null
    val named = fields.optString("person").trim()
    val person = people.find { it.equals(named, ignoreCase = true) }
        ?: people.find { nameSound(it) == nameSound(named) } ?: "Family"
    fun text(name: String) = if (fields.isNull(name)) null else fields.optString(name).trim().takeIf { it.isNotEmpty() }
    val time = text("time")?.let { runCatching { LocalTime.parse(it).withSecond(0).withNano(0) }.getOrNull() }
    val date = text("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val event = kind == "event" || date != null || time != null
    SpokenPlan(event, person, title, if (event) date ?: today else null, if (event) time else null)
}.getOrNull()

internal fun dayWithOrdinal(date: LocalDate): String {
    val day = date.dayOfMonth
    val suffix = if (day in 11..13) "th" else when (day % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "${date.format(spokenWeekday)} $day$suffix ${date.format(spokenMonth)}"
}

private val ordinalWords = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth",
    "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth", "nineteenth",
    "twentieth", "twenty-first", "twenty-second", "twenty-third", "twenty-fourth", "twenty-fifth", "twenty-sixth",
    "twenty-seventh", "twenty-eighth", "twenty-ninth", "thirtieth", "thirty-first")

internal fun dayInWords(date: LocalDate) =
    "${date.format(spokenWeekday)} the ${ordinalWords[date.dayOfMonth - 1]} of ${date.format(spokenMonth)}"

internal fun clockTime(time: LocalTime): String {
    val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
    val minutes = if (time.minute == 0) "" else ":%02d".format(time.minute)
    return "$hour$minutes ${if (time.hour < 12) "am" else "pm"}"
}

internal fun planSummary(plan: SpokenPlan): String {
    val owner = if (plan.person == "Family") "" else " for ${plan.person}"
    val date = plan.date ?: return "To-do$owner: ${plan.title}"
    return "${plan.title}$owner on ${dayInWords(date)}" + (plan.time?.let { " at ${clockTime(it)}" } ?: ", all day")
}

private val refusals = setOf("no", "nope", "cancel", "wrong", "stop", "dont", "incorrect", "again")
private val agreements = setOf("yes", "yeah", "yep", "yup", "correct", "ok", "okay", "sure", "confirm", "right", "add", "please")

internal fun spokenAnswer(words: String): Boolean? {
    val said = words.lowercase().replace("'", "").replace("’", "").split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
    return when {
        said.isEmpty() || said.size > 6 -> null
        said.any { it in refusals } -> false
        said.any { it in agreements } || said.joinToString(" ").contains("go ahead") -> true
        else -> null
    }
}
