package com.project.volunteer.shifts.intake

internal typealias IntakeShift = com.project.volunteer.shifts.contracts.Shift
internal typealias Window = com.project.volunteer.shifts.contracts.Window

private val timePattern = Regex("""([01]?\d|2[0-3])(?::([0-5]\d))?""")
internal fun clock(text: String): String? {
    val parts = timePattern.matchEntire(text.trim())?.groupValues ?: return null
    return parts[1].padStart(2, '0') + ":" + parts[2].ifEmpty { "00" }
}

private val saturday = Regex("""(?U)\b(sambata|samb|saturday|sat|суббота)\b\.?""")
private val sunday = Regex("""(?U)\b(duminica|dum|sunday|sun|воскресенье)\b\.?""")
internal fun dayCode(text: String) = when {
    saturday.matches(fold(text)) -> "SAT"
    sunday.matches(fold(text)) -> "SUN"
    else -> null
}

internal fun parseShifts(rows: List<CsvRow>, issues: MutableList<Issue>): List<IntakeShift> {
    val ids = mutableSetOf<String>()
    return rows.mapNotNull { row ->
        val start = clock(row["start"])
        val end = clock(row["end"])
        val day = dayCode(row["day"])
        val min = row["min"].toIntOrNull()
        val max = row["max"].toIntOrNull()
        val id = row["id"]
        val reason = when {
            id.isBlank() || row["post"].isBlank() -> "Lipsesc ID-ul sau postul."
            day == null -> "Folosiți sâmbătă sau duminică."
            start == null || end == null || start >= end -> "Corectați orele de început și sfârșit."
            min == null || max == null || min < 0 || max < min -> "Verificați 0 ≤ minim ≤ maxim."
            !ids.add(id.lowercase()) -> "ID de tură duplicat."
            else -> return@mapNotNull IntakeShift(id, day, start, end, row["post"], min, max)
        }
        issues += Issue("shifts", row.line, reason)
        null
    }.sortedBy { it.shiftId }
}

internal fun mergeWindows(windows: List<Window>): List<Window> {
    val result = mutableListOf<Window>()
    for (w in windows.sortedWith(compareBy(Window::day, Window::start))) {
        val last = result.lastOrNull()
        if (last != null && last.day == w.day && w.start <= last.end) {
            result[result.lastIndex] = last.copy(end = maxOf(last.end, w.end))
        } else result += w
    }
    return result
}

internal class Availability(shifts: List<IntakeShift>) {
    private val hours = shifts.groupBy { it.day }.mapValues { (day, items) ->
        Window(day, items.minOf { it.start }, items.maxOf { it.end })
    }
    private val period = Regex(
        """(?:(?:de la|intre) )?(?:ora )?(\d{1,2}(?::\d\d)?)\s*(?:-|pana la|la|si|to)\s*(?:ora )?(\d{1,2}(?::\d\d)?)"""
    )
    private val after = Regex("""(?:dupa|after) (?:ora )?(\d{1,2}(?::\d\d)?)""")

    // Fail closed on partial interpretations. Never turn a missing day into a weekend.
    fun parseAvailability(raw: String): List<Window> {
        // Line breaks separate clauses, so turn them into ';' before whitespace is folded away.
        val text = fold(raw.replace(Regex("[\\r\\n]+"), ";"))
            .replace(Regex("[\u2010-\u2015\u2212]"), "-")
            .replace(Regex("""\b(\d{1,2})\.(\d\d)\b"""), "$1:$2")
            .replace(saturday, "sat").replace(sunday, "sun")
            .replace(Regex("""(?U)\b(ambele zile|weekend|oricand|both days|anytime|выходные|оба дня)\b"""), "sat sun")
            .replace(Regex("""(sat|sun)\s*(?:\+|&|si|and|и|,)\s*(sat|sun)\b"""), "$1 $2")
            .replace(Regex("""(sat sun|sun sat),\s*all day"""), "$1 all day")
        val result = mutableListOf<Window?>()
        for (part in text.split(Regex("""[,;\n]|\s+(?:si|and|и)\s+(?=sat|sun)"""))) {
            if (part.isBlank()) continue
            val days = Regex("""(?U)\b(sat|sun)\b""").findAll(part).map { it.value.uppercase() }.toSet()
            if (days.isEmpty()) return emptyList()
            val words = part.replace(Regex("""(?U)\b(sat|sun|doar|only)\b"""), "")
                .trim(' ', ':').replace(Regex(" +"), " ")
            for (day in days) {
                val bounds = hours[day] ?: continue
                result += interval(words, bounds)
            }
        }
        return if (null in result) emptyList() else mergeWindows(result.filterNotNull())
    }

    private fun interval(words: String, bounds: Window): Window? {
        val range = period.matchEntire(words)?.groupValues
        val from = after.matchEntire(words)?.groupValues
        val (start, end) = when {
            range != null -> clock(range[1]) to clock(range[2])
            from != null -> clock(from[1]) to bounds.end
            words in listOf("", "toata ziua", "all day", "весь день") -> bounds.start to bounds.end
            words in listOf("dimineata", "morning", "утро") -> bounds.start to minOf(bounds.end, "12:00")
            words in listOf("dupa-amiaza", "dupa amiaza", "afternoon", "dupa pranz", "днем", "после обеда") ->
                maxOf(bounds.start, "12:00") to minOf(bounds.end, "16:00")
            words in listOf("seara", "evening", "вечер") -> maxOf(bounds.start, "16:00") to bounds.end
            else -> null to null
        }
        if (start == null || end == null || start >= end) return null
        return Window(bounds.day, start, end)
    }
}
