package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test

class ShoppingCodeTest {
    @Test fun labelsTheDayAnItemWasAdded() {
        assertEquals("Fri 4th December", addedLabel(java.time.LocalDate.of(2026, 12, 4)))
        assertEquals("Tue 1st December", addedLabel(java.time.LocalDate.of(2026, 12, 1)))
        assertEquals("Sat 12th December", addedLabel(java.time.LocalDate.of(2026, 12, 12)))
        assertEquals("Wed 23rd December", addedLabel(java.time.LocalDate.of(2026, 12, 23)))
    }

    @Test fun linksToTheNamedShortcutWithTheListAsInput() = assertEquals(
        "shortcuts://run-shortcut?name=Shopping%20list&input=text&text=2%20litres%20of%20milk%0AFish%20%26%20chips",
        phoneShortcutLink("2 litres of milk\nFish & chips"))
}
