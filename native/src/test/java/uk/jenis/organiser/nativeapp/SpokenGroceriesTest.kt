package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenGroceriesTest {
    private fun heard(words: String, vararg items: String) = assertEquals(items.toList(), spokenGroceries(words))

    @Test fun splitsSeveralItems() = heard("milk and eggs and bread", "Milk", "Eggs", "Bread")
    @Test fun keepsPairedFoodsTogether() = heard("fish and chips and salt and vinegar crisps", "Fish & chips", "Salt & vinegar crisps")
    @Test fun convertsCounts() = heard("six eggs and twenty four bread rolls", "6 eggs", "24 bread rolls")
    @Test fun convertsWeights() = heard("five hundred grams of mince", "500g mince")
    @Test fun convertsHundredsWithAnd() = heard("two hundred and fifty grams of butter", "250g butter")
    @Test fun convertsKilos() = heard("two kilos of potatoes and a kilo of carrots", "2kg potatoes", "A kilo of carrots")
    @Test fun convertsVolumes() = heard("two liters of milk and one litre of cream", "2 litres of milk", "1 litre of cream")
    @Test fun convertsMillilitres() = heard("three hundred milliliters of double cream", "300ml double cream")
    @Test fun convertsHalves() = heard("two and a half kilos of flour and half a kilo of sugar", "2½kg flour", "½kg sugar")
    @Test fun convertsDozens() = heard("a dozen eggs and half a dozen rolls", "12 eggs", "6 rolls")
    @Test fun repairsMisheardLeadingNumbers() = heard("to pints of milk", "2 pints of milk")
    @Test fun dropsFillersAndNoise() = heard("um add the [unk] bananas", "Bananas")
    @Test fun ignoresNoiseOnly() = heard("huh")
    @Test fun stopsOnCommand() = assertEquals(Dictation(emptyList(), true), dictation("stop listening"))
    @Test fun keepsItemsSaidBeforeStopping() = assertEquals(Dictation(listOf("Milk"), true), dictation("milk that's it"))
    @Test fun carriesOnWithoutCommand() = assertEquals(Dictation(listOf("Stop cock"), false), dictation("stop cock"))
    @Test fun undoesOnCommand() = assertEquals(Dictation(emptyList(), false, true), dictation("delete that"))
    @Test fun undoesOnSingleWord() = assertEquals(Dictation(emptyList(), false, true), dictation("delete"))
    @Test fun undoesLastItemOnCommand() = assertEquals(Dictation(emptyList(), false, true), dictation("no remove the last one"))
    @Test fun addsItemsThatMentionDeleting() = assertEquals(Dictation(listOf("Delete key cleaner"), false), dictation("delete key cleaner"))
    @Test fun tidiesOnlineTranscripts() = heard(spokenWords("Two litres of milk, 500g of mince, and six eggs.", "to leaders of milk"),
        "2 litres of milk", "500g mince", "6 eggs")
    @Test fun prefersOfflineWordsOverInventedOnes() = assertEquals("bananas", spokenWords("Thank you.", "bananas"))
    @Test fun ignoresOnlineEchoOfItsHint() = assertEquals("huh", spokenWords("Milk, mince, eggs, courgettes.", "huh"))
    @Test fun ignoresOnlineTextFarLongerThanWasSaid() = assertEquals("bread", spokenWords("I went to the shop to buy some bread and then came home again", "bread"))
    @Test fun fallsBackWhenOnlineHearsNothing() = assertEquals("bananas", spokenWords(" ", "bananas"))
    @Test fun leavesPlainItemsAlone() = heard("washing up liquid", "Washing up liquid")
}
