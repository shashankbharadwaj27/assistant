package app.localassistant

/** Turns spoken numbers ("five", "twenty five") into digits. */
object Words {
    private val small = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
        "eighteen" to 18, "nineteen" to 19
    )
    private val tens = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
    )

    private fun value(w: String): Int? = small[w] ?: tens[w] ?: w.toIntOrNull()

    fun firstNumber(text: String): Int? {
        var cur = 0
        var found = false
        for (w in text.lowercase().split(Regex("\\s+"))) {
            val v = value(w)
            if (v != null) { cur += v; found = true }
            else if (w == "hundred" && found) cur = (if (cur == 0) 1 else cur) * 100
            else if (found) break
        }
        return if (found) cur else null
    }

    fun durationSeconds(text: String): Int {
        val s = text.lowercase()
            .replace("half an hour", "30 minutes")
            .replace("half hour", "30 minutes")
            .replace(Regex("\\b(a|an) (hour|minute|second)"), "1 \$2")
        var total = 0
        var cur = 0
        for (w in s.split(Regex("\\s+"))) {
            val v = value(w)
            when {
                v != null -> cur += v
                w == "hundred" -> cur = (if (cur == 0) 1 else cur) * 100
                w.startsWith("hour") -> { total += cur * 3600; cur = 0 }
                w.startsWith("min") -> { total += cur * 60; cur = 0 }
                w.startsWith("sec") -> { total += cur; cur = 0 }
            }
        }
        return total
    }

    /** "nine eight seven" -> "987". Returns null if any word isn't a digit word. */
    fun spokenDigits(text: String): String? {
        val sb = StringBuilder()
        for (w in text.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val d = when {
                w == "oh" -> 0
                small[w] != null && small[w]!! < 10 -> small[w]
                w.all { it.isDigit() } -> { sb.append(w); continue }
                else -> return null
            }
            sb.append(d)
        }
        return sb.toString().ifEmpty { null }
    }
}
