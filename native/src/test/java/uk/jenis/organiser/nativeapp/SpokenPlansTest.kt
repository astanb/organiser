package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SpokenPlansTest {
    private val people = listOf("General", "Jeni", "Alex", "Bella", "Remy")

    @Test
    fun readsATimedEvent() {
        val plan = spokenPlan("""{"kind":"event","person":"bella","title":"Swimming","date":"2026-12-10","time":"16:30"}""", people, false)
        assertEquals(SpokenPlan(true, "Bella", "Swimming", LocalDate.of(2026, 12, 10), LocalTime.of(16, 30)), plan)
        assertEquals("Swimming for Bella on Thursday the tenth of December at 4:30 pm", planSummary(plan!!))
    }

    @Test
    fun readsAnAllDayFamilyEvent() {
        val plan = spokenPlan("""{"kind":"event","person":"Family","title":"Trip to the zoo","date":"2026-12-20","time":null}""", people, false)
        assertEquals("General", plan!!.person)
        assertEquals("Trip to the zoo on Sunday the twentieth of December, all day", planSummary(plan))
    }

    @Test
    fun readsAToDoWithoutADate() {
        val plan = spokenPlan("""{"kind":"todo","person":"Alex","title":"Put the bins out","date":null,"time":null}""", people, false)
        assertEquals(SpokenPlan(false, "Alex", "Put the bins out", null, null), plan)
        assertEquals("To-do for Alex: Put the bins out", planSummary(plan!!))
    }

    @Test
    fun leavesTheDayAndPersonOpenWhenTheyWereNotSaid() {
        val plan = spokenPlan("""{"kind":"event","person":null,"title":"Dentist","date":null,"time":"09:00"}""", people, false)
        assertEquals(SpokenPlan(true, null, "Dentist", null, LocalTime.of(9, 0)), plan)
        assertEquals(true, plan!!.needsPerson)
        assertEquals(true, plan.needsDate)
    }

    @Test
    fun treatsAnythingSaidOnTheEventButtonAsAnEvent() {
        val plan = spokenPlan("""{"kind":"todo","person":"Bella","title":"Swimming","date":null,"time":null}""", people, true)
        assertEquals(SpokenPlan(true, "Bella", "Swimming", null, null), plan)
        assertEquals(true, plan!!.needsDate)
    }

    @Test
    fun givesAnUnnamedToDoToTheFamily() {
        val plan = spokenPlan("""{"kind":"todo","person":null,"title":"Put the bins out","date":null,"time":null}""", people, false)
        assertEquals(SpokenPlan(false, "General", "Put the bins out", null, null), plan)
        assertEquals(false, plan!!.needsPerson || plan.needsDate)
    }

    @Test
    fun understandsWhoseCalendarWasSaid() {
        assertEquals("Jeni", spokenPerson("Jenny's", people))
        assertEquals("Bella", spokenPerson("It's for Bella.", people))
        assertEquals("General", spokenPerson("Everyone", people))
        assertEquals("General", spokenPerson("the family one", people))
        assertNull(spokenPerson("um", people))
    }

    @Test
    fun understandsTheDayThatWasSaid() {
        assertEquals(SpokenDay(LocalDate.of(2026, 12, 15), null), spokenDay("""{"date":"2026-12-15","time":null}"""))
        assertEquals(SpokenDay(LocalDate.of(2026, 12, 15), LocalTime.of(16, 0)), spokenDay("""{"date":"2026-12-15","time":"16:00"}"""))
        assertNull(spokenDay("""{"date":null,"time":null}"""))
    }

    @Test
    fun matchesANameSpelledTheWayItSounds() {
        val plan = spokenPlan("""{"kind":"event","person":"Jenny","title":"Hairdresser","date":"2026-12-15","time":"14:00"}""", people, false)
        assertEquals("Jeni", plan!!.person)
    }

    @Test
    fun ignoresUnclearOrBrokenReplies() {
        assertNull(spokenPlan("""{"kind":"unclear","person":"Family","title":"Weather inquiry","date":null,"time":null}""", people, false))
        assertNull(spokenPlan("not json", people, false))
    }

    @Test
    fun understandsSpokenAnswers() {
        assertEquals(true, spokenAnswer("yes please"))
        assertEquals(true, spokenAnswer("Yeah, that's right."))
        assertEquals(false, spokenAnswer("no"))
        assertEquals(false, spokenAnswer("no that's wrong"))
        assertEquals(false, spokenAnswer("don't add it"))
        assertNull(spokenAnswer("the"))
        assertNull(spokenAnswer(""))
    }
}
