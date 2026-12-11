package uk.jenis.organiser.nativeapp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderSpeechTest {
    private val zone = ZoneId.of("Europe/London")
    private val rules = ReminderRules()
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun quietTimeEndsAtSevenOnWeekdaysAndNineAtWeekends() {
        assertEquals(at("2026-12-11T07:00"), quietEnd(at("2026-12-11T06:30"), zone, rules))
        assertEquals(at("2026-12-12T09:00"), quietEnd(at("2026-12-12T07:30"), zone, rules))
        assertEquals(at("2026-12-13T09:00"), quietEnd(at("2026-12-13T08:59"), zone, rules))
    }

    @Test
    fun daytimeAndEveningAreNotQuiet() {
        assertEquals(at("2026-12-11T07:00"), quietEnd(at("2026-12-11T07:00"), zone, rules))
        assertEquals(at("2026-12-11T18:00"), quietEnd(at("2026-12-11T18:00"), zone, rules))
        assertEquals(at("2026-12-12T06:00"), quietEnd(at("2026-12-12T06:00"), zone, rules.copy(weekendQuietUntil = 0)))
    }

    @Test
    fun aDaytimeReminderChimesAndSpeaksAtOnce() {
        assertEquals(listOf(Delivery(at("2026-12-11T15:00"), true, true, true)),
            deliveries(at("2026-12-11T15:00"), at("2026-12-11T16:00"), zone, rules))
    }

    @Test
    fun anEarlyReminderChimesThenSpeaksWhenQuietTimeEnds() {
        assertEquals(listOf(Delivery(at("2026-12-11T06:30"), true, true, false), Delivery(at("2026-12-11T07:00"), false, false, true)),
            deliveries(at("2026-12-11T06:30"), at("2026-12-11T07:30"), zone, rules))
    }

    @Test
    fun holdingBothKeepsTheEarlyReminderSilentUntilQuietTimeEnds() {
        assertEquals(listOf(Delivery(at("2026-12-11T06:30"), true, false, false), Delivery(at("2026-12-11T07:00"), true, true, true)),
            deliveries(at("2026-12-11T06:30"), at("2026-12-11T07:30"), zone, rules.copy(quietTone = true)))
    }

    @Test
    fun nothingIsReplayedOnceTheEventHasStarted() {
        assertEquals(listOf(Delivery(at("2026-12-11T05:30"), true, true, false)),
            deliveries(at("2026-12-11T05:30"), at("2026-12-11T06:30"), zone, rules))
    }

    @Test
    fun aSwitchedOffToneStaysOff() {
        assertEquals(listOf(Delivery(at("2026-12-11T15:00"), true, false, true)),
            deliveries(at("2026-12-11T15:00"), at("2026-12-11T16:00"), zone, rules.copy(tone = false)))
    }

    @Test
    fun saysTheDayAndTimeOfTheEvent() {
        assertEquals("Reminder. Sam: Swimming, today at 4 pm.",
            spokenReminder("Sam: Swimming", at("2026-12-11T16:00"), at("2026-12-11T15:00"), zone))
        assertEquals("Reminder. Dentist, tomorrow at 8:30 am.",
            spokenReminder("Dentist", at("2026-12-12T08:30"), at("2026-12-11T18:00"), zone))
    }

    @Test
    fun describesHowLongIsLeft() {
        assertEquals("In one hour", leadText(60))
        assertEquals("In 2 hours", leadText(120))
        assertEquals("In 30 min", leadText(30))
    }

    @Test
    fun postsAConsistentMessage() {
        val sent = JSONObject(reminderPayload("Reminder. Sam: Swimming, today at 4 pm.", "Swimming", "Sam",
            at("2026-12-11T16:00"), "before_event", at("2026-12-11T15:00"), zone))
        assertEquals(setOf("source", "version", "type", "stage", "message", "title", "person", "start", "sent"), sent.keys().asSequence().toSet())
        assertEquals("reminder", sent.getString("type"))
        assertEquals("2026-12-11T16:00:00Z", sent.getString("start"))
        assertEquals("Sam", sent.getString("person"))
    }

    @Test
    fun acceptsOnlyFullWebAddresses() {
        assertEquals(true, isWebhookAddress("http://nodered.local:1880/organiser/say"))
        assertEquals(false, isWebhookAddress("nodered.local:1880/say"))
        assertEquals(false, isWebhookAddress("http://"))
    }
}
