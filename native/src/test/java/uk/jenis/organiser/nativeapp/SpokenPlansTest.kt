package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SpokenPlansTest {
    private val people = listOf("Family", "Jeni", "Alex", "Bella", "Remy")
    private val today = LocalDate.of(2026, 12, 8)

    @Test
    fun readsATimedEvent() {
        val plan = spokenPlan("""{"kind":"event","person":"bella","title":"Swimming","date":"2026-12-10","time":"16:30"}""", people, today)
        assertEquals(SpokenPlan(true, "Bella", "Swimming", LocalDate.of(2026, 12, 10), LocalTime.of(16, 30)), plan)
        assertEquals("Swimming for Bella on Thursday the tenth of December at 4:30 pm", planSummary(plan!!))
    }

    @Test
    fun readsAnAllDayFamilyEvent() {
        val plan = spokenPlan("""{"kind":"event","person":"Family","title":"Trip to the zoo","date":"2026-12-20","time":null}""", people, today)
        assertEquals("Trip to the zoo on Sunday the twentieth of December, all day", planSummary(plan!!))
    }

    @Test
    fun readsAToDoWithoutADate() {
        val plan = spokenPlan("""{"kind":"todo","person":"Alex","title":"Put the bins out","date":null,"time":null}""", people, today)
        assertEquals(SpokenPlan(false, "Alex", "Put the bins out", null, null), plan)
        assertEquals("To-do for Alex: Put the bins out", planSummary(plan!!))
    }

    @Test
    fun putsATimeWithNoDateOnToday() {
        val plan = spokenPlan("""{"kind":"event","person":"Nobody","title":"Dentist","date":null,"time":"09:00"}""", people, today)
        assertEquals(SpokenPlan(true, "Family", "Dentist", today, LocalTime.of(9, 0)), plan)
    }

    @Test
    fun matchesANameSpelledTheWayItSounds() {
        val plan = spokenPlan("""{"kind":"event","person":"Jenny","title":"Hairdresser","date":"2026-12-15","time":"14:00"}""", people, today)
        assertEquals("Jeni", plan!!.person)
    }

    @Test
    fun ignoresUnclearOrBrokenReplies() {
        assertNull(spokenPlan("""{"kind":"unclear","person":"Family","title":"Weather inquiry","date":null,"time":null}""", people, today))
        assertNull(spokenPlan("not json", people, today))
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
