package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RecurrenceTest {
    private val london = ZoneId.of("Europe/London")
    private val tuesday = LocalDate.of(2026, 12, 15)

    @Test
    fun writesRulesTheCalendarUnderstands() {
        assertEquals("", recurrenceRule(Recurrence(Repeat.NEVER, null), false, london))
        assertEquals("FREQ=WEEKLY", recurrenceRule(Recurrence(Repeat.WEEKLY, null), false, london))
        assertEquals("FREQ=WEEKLY;INTERVAL=2;UNTIL=20270331T225959Z",
            recurrenceRule(Recurrence(Repeat.FORTNIGHTLY, LocalDate.of(2027, 3, 31)), false, london))
        assertEquals("FREQ=YEARLY;UNTIL=20300101", recurrenceRule(Recurrence(Repeat.YEARLY, LocalDate.of(2030, 1, 1)), true, london))
    }

    @Test
    fun readsBackItsOwnRules() {
        for (repeat in Repeat.entries) for (allDay in listOf(true, false)) for (lastDay in listOf(null, LocalDate.of(2027, 7, 4))) {
            val expected = Recurrence(repeat, lastDay.takeIf { repeat != Repeat.NEVER })
            assertEquals(expected, recurrence(recurrenceRule(expected, allDay, london), tuesday, london))
        }
    }

    @Test
    fun readsSimpleRulesMadeOnAPhone() {
        assertEquals(Recurrence(Repeat.WEEKLY, null), recurrence("FREQ=WEEKLY;WKST=MO;BYDAY=TU", tuesday, london))
        assertEquals(Recurrence(Repeat.MONTHLY, null), recurrence("FREQ=MONTHLY;INTERVAL=1;BYMONTHDAY=15", tuesday, london))
        assertEquals(Recurrence(Repeat.YEARLY, null), recurrence("FREQ=YEARLY;BYMONTH=12;BYMONTHDAY=15", tuesday, london))
    }

    @Test
    fun leavesRulesItCannotRepresentAlone() {
        assertNull(recurrence("FREQ=WEEKLY;BYDAY=MO,WE", tuesday, london))
        assertNull(recurrence("FREQ=WEEKLY;BYDAY=WE", tuesday, london))
        assertNull(recurrence("FREQ=MONTHLY;BYDAY=3TU", tuesday, london))
        assertNull(recurrence("FREQ=DAILY;COUNT=10", tuesday, london))
        assertNull(recurrence("FREQ=WEEKLY;INTERVAL=3", tuesday, london))
        assertNull(recurrence("FREQ=HOURLY", tuesday, london))
    }

    @Test
    fun convertsEventLengths() {
        assertEquals("PT3600S", eventDuration(3_600_000, false))
        assertEquals("P2D", eventDuration(172_800_000, true))
        assertEquals(3_600_000L, durationMillis("PT3600S"))
        assertEquals(3_600_000L, durationMillis("P3600S"))
        assertEquals(5_400_000L, durationMillis("PT1H30M"))
        assertEquals(86_400_000L, durationMillis("P1D"))
        assertNull(durationMillis("soon"))
    }
}
