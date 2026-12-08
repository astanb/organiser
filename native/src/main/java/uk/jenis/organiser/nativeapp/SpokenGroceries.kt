package uk.jenis.organiser.nativeapp

private val smallNumbers = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
    "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    .withIndex().associate { it.value to it.index }
private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    .withIndex().associate { it.value to (it.index + 2) * 10 }
private val multipliers = mapOf("hundred" to 100, "thousand" to 1000, "dozen" to 12)
private val misheardLeadingNumbers = mapOf("to" to "two", "too" to "two", "for" to "four", "won" to "one", "ate" to "eight")
private val fillers = setOf("um", "uh", "er", "erm", "huh", "hmm", "and", "also", "then", "add", "please", "the", "[unk]")
private val pairedFoods = listOf("fish and chips", "salt and vinegar", "salt and pepper", "cheese and onion",
    "mac and cheese", "macaroni and cheese", "sweet and sour", "ham and cheese", "cookies and cream",
    "gin and tonic", "bread and butter", "sausage and mash", "bubble and squeak", "half and half")
private val abbreviatedUnits = listOf(
    "kilograms|kilogram|kilos|kilo" to "kg", "millilitres|millilitre|milliliters|milliliter|mils" to "ml",
    "grams|gram" to "g")
private val quantity = "([0-9]+[½¼¾]?|[½¼¾])"

private val stopPhrase = Regex("(^| )(stop listening|stop|that's it|that is it|that's all|that is all|finished|i'm done|done)$")

private val undoPhrase = Regex("^(no )?(undo|delete|remove|undo that|delete that|remove that|scratch that|not that|delete (the )?last (one|item)|remove (the )?last (one|item))$")

internal data class Dictation(val items: List<String>, val stop: Boolean, val undo: Boolean = false)

internal fun dictation(heard: String): Dictation {
    val words = heard.lowercase().trim()
    if (undoPhrase.matches(words)) return Dictation(emptyList(), stop = false, undo = true)
    val stop = stopPhrase.containsMatchIn(words)
    return Dictation(spokenGroceries(if (stop) words.replace(stopPhrase, "") else words), stop)
}

internal fun spokenGroceries(heard: String): List<String> {
    var text = " " + heard.lowercase().replace("[unk]", " ").replace(Regex("\\s+"), " ").trim() + " "
    pairedFoods.forEach { pair -> text = text.replace(" $pair ", " ${pair.replace(" and ", " & ")} ") }
    text = text.replace(" half a dozen ", " six ").replace(" a couple of ", " two ")
    return digits(text.trim().split(' ').filter { it.isNotEmpty() }).joinToString(" ")
        .split(Regex(" and | then | next | comma "))
        .map { tidy(it) }.filter { it.isNotEmpty() }
}

private fun digits(words: List<String>): List<String> {
    val out = mutableListOf<String>()
    var index = 0
    while (index < words.size) {
        var total = 0
        var current = 0
        var cursor = index
        var previous = ""
        while (cursor < words.size) {
            val word = if (cursor == 0 && words.size > 1) misheardLeadingNumbers[words[cursor]] ?: words[cursor] else words[cursor]
            val next = words.getOrNull(cursor + 1)
            when {
                word in smallNumbers && previous != "small" && !(previous == "tens" && smallNumbers.getValue(word) > 9) -> {
                    current += smallNumbers.getValue(word); previous = "small"
                }
                word in tens && previous != "small" && previous != "tens" -> { current += tens.getValue(word); previous = "tens" }
                word in multipliers && previous.isNotEmpty() -> {
                    val scaled = maxOf(current, 1) * multipliers.getValue(word)
                    if (word == "thousand") { total += scaled; current = 0 } else current = scaled
                    previous = "multiplier"
                }
                (word == "a" || word == "an") && previous.isEmpty() && next in multipliers -> { current = 1; previous = "article" }
                word == "and" && previous == "multiplier" && (next in smallNumbers || next in tens) -> previous = "joiner"
                else -> break
            }
            cursor++
        }
        if (cursor == index) { out += words[index]; index++; continue }
        val number = (total + current).toString()
        val rest = words.drop(cursor)
        val fraction = when {
            rest.take(3) == listOf("and", "a", "half") -> "½" to 3
            rest.take(3) == listOf("and", "a", "quarter") -> "¼" to 3
            rest.take(3) == listOf("and", "three", "quarters") -> "¾" to 3
            else -> "" to 0
        }
        out += number + fraction.first
        index = cursor + fraction.second
    }
    return out
}

private fun tidy(item: String): String {
    var text = " " + item.trim().split(' ').dropWhile { it in fillers }.joinToString(" ") + " "
    text = text.replace(" half a ", " ½ ").replace(" half an ", " ½ ").replace(" a quarter of a ", " ¼ ")
    abbreviatedUnits.forEach { (spoken, short) ->
        text = text.replace(Regex(" $quantity ($spoken) (of )?")) { " ${it.groupValues[1]}$short " }
    }
    text = text.replace(Regex(" $quantity ?(kg|ml|g) (of )?")) { " ${it.groupValues[1]}${it.groupValues[2]} " }
    text = text.replace(Regex(" $quantity (liters|liter|litres|litre) ")) {
        " ${it.groupValues[1]} ${if (it.groupValues[1] in setOf("1", "½", "¼", "¾")) "litre" else "litres"} "
    }
    return text.trim().replaceFirstChar { it.uppercase() }
}
