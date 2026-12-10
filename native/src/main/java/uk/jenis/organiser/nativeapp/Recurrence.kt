package uk.jenis.organiser.nativeapp

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal enum class Repeat(val label: String, val rule: String, val spoken: String) {
    NEVER("Never", "", ""),
    DAILY("Daily", "FREQ=DAILY", "every day"),
    WEEKLY("Weekly", "FREQ=WEEKLY", "every week"),
    FORTNIGHTLY("Fortnightly", "FREQ=WEEKLY;INTERVAL=2", "every two weeks"),
    MONTHLY("Monthly", "FREQ=MONTHLY", "every month"),
    YEARLY("Yearly", "FREQ=YEARLY", "every year")
}

internal data class Recurrence(val repeat: Repeat, val lastDay: LocalDate?)

private val untilDay = DateTimeFormatter.BASIC_ISO_DATE
private val untilMoment = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private val weekdays = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
private val understoodParts = setOf("FREQ", "INTERVAL", "UNTIL", "WKST", "BYDAY", "BYMONTHDAY", "BYMONTH")

internal fun recurrenceRule(recurrence: Recurrence, allDay: Boolean, zone: ZoneId): String {
    if (recurrence.repeat == Repeat.NEVER) return ""
    val last = recurrence.lastDay ?: return recurrence.repeat.rule
    val until = if (allDay) last.format(untilDay)
        else last.plusDays(1).atStartOfDay(zone).minusSeconds(1).withZoneSameInstant(ZoneOffset.UTC).format(untilMoment) + "Z"
    return "${recurrence.repeat.rule};UNTIL=$until"
}

internal fun recurrence(rule: String, firstDay: LocalDate, zone: ZoneId): Recurrence? {
    if (rule.isBlank()) return Recurrence(Repeat.NEVER, null)
    val parts = rule.split(';').filter { it.isNotBlank() }
        .associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").uppercase() }
    if (!understoodParts.containsAll(parts.keys)) return null
    val frequency = parts["FREQ"]
    val interval = parts["INTERVAL"]?.let { it.toIntOrNull() ?: return null } ?: 1
    val repeat = when {
        frequency == "WEEKLY" && interval == 2 -> Repeat.FORTNIGHTLY
        interval != 1 -> return null
        frequency == "DAILY" -> Repeat.DAILY
        frequency == "WEEKLY" -> Repeat.WEEKLY
        frequency == "MONTHLY" -> Repeat.MONTHLY
        frequency == "YEARLY" -> Repeat.YEARLY
        else -> return null
    }
    val matchesFirstDay = parts["BYDAY"].let { it == null || frequency == "WEEKLY" && it == weekdays[firstDay.dayOfWeek.value - 1] } &&
        parts["BYMONTHDAY"].let { it == null || frequency in setOf("MONTHLY", "YEARLY") && it == firstDay.dayOfMonth.toString() } &&
        parts["BYMONTH"].let { it == null || frequency == "YEARLY" && it == firstDay.monthValue.toString() }
    if (!matchesFirstDay) return null
    val until = parts["UNTIL"] ?: return Recurrence(repeat, null)
    val lastDay = runCatching {
        if (until.length == 8) LocalDate.parse(until, untilDay) else {
            val moment = LocalDateTime.parse(until.removeSuffix("Z"), untilMoment)
            if (until.endsWith("Z")) moment.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDate() else moment.toLocalDate()
        }
    }.getOrNull() ?: return null
    return Recurrence(repeat, lastDay)
}

internal fun eventDuration(millis: Long, allDay: Boolean) =
    if (allDay) "P${maxOf(1, millis / 86_400_000L)}D" else "PT${millis / 1000}S"

private val durationShape = Regex("\\+?P(?:(\\d+)W)?(?:(\\d+)D)?T?(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?")

internal fun durationMillis(text: String): Long? {
    val amounts = durationShape.matchEntire(text.trim().uppercase())?.groupValues?.drop(1)?.map { it.toLongOrNull() ?: 0 } ?: return null
    val seconds = amounts[0] * 604_800 + amounts[1] * 86_400 + amounts[2] * 3_600 + amounts[3] * 60 + amounts[4]
    return (seconds * 1000).takeIf { it > 0 }
}
