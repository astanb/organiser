package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaithfulSpeechTest {
    @Test
    fun acceptsTheItemWithAFillerAndDifferentSpelling() {
        assertTrue(saysWhatWasAsked(" Uh, bird's eye potato waffles.", "Birdseye potato waffles"))
    }

    @Test
    fun acceptsNumbersSpokenAsWords() {
        assertTrue(saysWhatWasAsked("Two liters of milk.", "2 litres of milk"))
    }

    @Test
    fun rejectsAnInventedSentence() {
        assertFalse(saysWhatWasAsked("Doing this line, not comfortable recording this line.", "Birdseye potato waffles"))
    }

    @Test
    fun rejectsADifferentShortPhrase() {
        assertFalse(saysWhatWasAsked("I don't know.", "Eggs, bread"))
    }
}
