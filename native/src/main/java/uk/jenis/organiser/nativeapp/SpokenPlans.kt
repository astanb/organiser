package uk.jenis.organiser.nativeapp

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class SpokenPlan(val event: Boolean, val person: String?, val title: String, val date: LocalDate?, val time: LocalTime?,
                                 val repeat: Repeat = Repeat.NEVER) {
    val needsPerson get() = event && person == null
    val needsDate get() = event && date == null
}

internal data class SpokenDay(val date: LocalDate, val time: LocalTime?)

private val promptDay = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd", Locale.UK)
private val spokenWeekday = DateTimeFormatter.ofPattern("EEEE", Locale.UK)
private val spokenMonth = DateTimeFormatter.ofPattern("MMMM", Locale.UK)

internal fun planInstructions(people: List<String>, today: LocalDate, preferEvent: Boolean): String {
    val names = people.filterNot { it == everyone }.joinToString(", ")
    val fallback = if (preferEvent) "event" else "to-do"
    return "You turn one spoken sentence into an entry for a family organiser. Today is ${today.format(promptDay)}. " +
        "People: $names. The sentence was transcribed from speech, so a name may be spelled differently " +
        "(for example Jenny for Jeni); always use the closest-sounding person's exact spelling. Reply with one JSON object only, with these keys: \"kind\" (\"event\", \"todo\" or \"unclear\"), " +
        "\"person\" (one of the people, \"$everyone\" when the whole family or everybody is named, or null when nobody is named), " +
        "\"title\" (a short title in sentence case, without the person, date or time), " +
        "\"date\" (\"YYYY-MM-DD\" or null), \"time\" (24-hour \"HH:MM\" or null), " +
        "\"repeat\" (\"none\", \"daily\", \"weekly\", \"fortnightly\", \"monthly\" or \"yearly\"). " +
        "For a repeating event, such as \"every Tuesday\", the date is its first occurrence from today onwards. " +
        "An event is something that happens on a day, such as an appointment, class, activity, visit, party or outing; " +
        "it is still an event when no day is said. A to-do is a chore or job to get done. If the sentence gives a date or a time it is an event. " +
        "The date is null unless the sentence says which day, and a time alone does not say which day. British English: \"half four\" is 16:30, and \"a week on Friday\" is seven days " +
        "after the coming Friday. A time with no am or pm means the usual waking-hours time. " +
        "If it is unclear whether it is an event or a to-do, choose $fallback; a bare name of a thing, such as \"Parents evening\", is a request to add it. " +
        "Only a question or unrelated chatter is \"unclear\"."
}

private fun nameSound(name: String) = name.lowercase().filter { it.isLetter() }
    .replace(Regex("(ie|ey|ee|y)$"), "i").replace(Regex("(.)\\1"), "$1")

internal fun spokenPlan(reply: String, people: List<String>, preferEvent: Boolean): SpokenPlan? = runCatching {
    val fields = JSONObject(reply)
    val kind = fields.optString("kind")
    val title = fields.optString("title").trim()
    if (kind !in setOf("event", "todo") || title.isEmpty()) return null
    val person = fields.text("person")?.let { namedPerson(currentName(it), people) }
    val time = fields.clock()
    val date = fields.day()
    val event = preferEvent || kind == "event" || date != null || time != null
    val repeat = Repeat.entries.find { it != Repeat.NEVER && it.name.equals(fields.text("repeat"), ignoreCase = true) } ?: Repeat.NEVER
    SpokenPlan(event, if (event) person else person ?: everyone, title, date, time, if (event) repeat else Repeat.NEVER)
}.getOrNull()

private fun JSONObject.text(name: String) = if (isNull(name)) null else optString(name).trim().takeIf { it.isNotEmpty() }
private fun JSONObject.clock() = text("time")?.let { runCatching { LocalTime.parse(it).withSecond(0).withNano(0) }.getOrNull() }
private fun JSONObject.day() = text("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun namedPerson(named: String, people: List<String>) =
    people.find { it.equals(named, ignoreCase = true) } ?: people.find { nameSound(it) == nameSound(named) }

private val everybody = setOf("general", "family", "everyone", "everybody", "all", "us", "shared")

internal fun spokenPerson(words: String, people: List<String>): String? {
    val said = words.lowercase().replace("'s", "").replace("’s", "").split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
    if (said.isEmpty() || said.size > 6) return null
    return said.firstNotNullOfOrNull { namedPerson(it, people.filterNot { name -> name == everyone }) }
        ?: everyone.takeIf { said.any { it in everybody } }
}

internal fun dayInstructions(today: LocalDate) =
    "Someone was asked what day an event is on and replied with the sentence below. Today is ${today.format(promptDay)}. " +
        "Reply with one JSON object only, with these keys: \"date\" (\"YYYY-MM-DD\", or null if no day was said) and " +
        "\"time\" (24-hour \"HH:MM\" if a time was said, otherwise null). British English: \"a week on Friday\" is seven days " +
        "after the coming Friday. A day of the month alone, such as \"the twentieth\", means the next such day from today onwards. " +
        "A time with no am or pm means the usual waking-hours time."

internal fun spokenDay(reply: String): SpokenDay? = runCatching {
    val fields = JSONObject(reply)
    fields.day()?.let { SpokenDay(it, fields.clock()) }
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
    val owner = if (plan.person == null || plan.person == everyone) "" else " for ${plan.person}"
    val date = plan.date ?: return "To-do$owner: ${plan.title}"
    val days = if (plan.repeat == Repeat.NEVER) "on ${dayInWords(date)}" else "${plan.repeat.spoken} from ${dayInWords(date)}"
    return "${plan.title}$owner $days" + (plan.time?.let { " at ${clockTime(it)}" } ?: ", all day")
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
