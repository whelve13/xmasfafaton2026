package com.project.volunteer.shifts.intake

internal typealias IntakeShift = com.project.volunteer.shifts.contracts.Shift
internal typealias Window = com.project.volunteer.shifts.contracts.Window

private val timePattern = Regex("""([01]?\d|2[0-3])(?::([0-5]\d))?""")
internal fun clock(text: String): String? {
    val parts = timePattern.matchEntire(text.trim())?.groupValues ?: return null
    return parts[1].padStart(2, '0') + ":" + parts[2].ifEmpty { "00" }
}

private val monday = Regex("""(?U)\b(luni|lun|monday|mon|понедельник|пн)\b\.?""")
private val tuesday = Regex("""(?U)\b(marti|mar|tuesday|tue|вторник|вт)\b\.?""")
private val wednesday = Regex("""(?U)\b(miercuri|mie|wednesday|wed|среда|среду|ср)\b\.?""")
private val thursday = Regex("""(?U)\b(joi|thursday|thu|четверг|чт)\b\.?""")
private val friday = Regex("""(?U)\b(vineri|vin|friday|fri|пятница|пятницу|пт)\b\.?""")
private val saturday = Regex("""(?U)\b(sambata|samb|sam|saturday|sat|суббота|субботу|сб)\b\.?""")
private val sunday = Regex("""(?U)\b(duminica|dum|sunday|sun|воскресенье|вс)\b\.?""")
private val allDayTokens = Regex("""(?U)\b(mon|tue|wed|thu|fri|sat|sun)\b""")

internal fun dayCode(text: String) = when {
    monday.matches(fold(text)) -> "MON"
    tuesday.matches(fold(text)) -> "TUE"
    wednesday.matches(fold(text)) -> "WED"
    thursday.matches(fold(text)) -> "THU"
    friday.matches(fold(text)) -> "FRI"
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

internal class Availability(private val shifts: List<IntakeShift>) {
    private val hours = shifts.groupBy { it.day }.mapValues { (day, items) ->
        Window(day, items.minOf { it.start }, items.maxOf { it.end })
    }
    private val period = Regex(
        """(?:(?:de la|intre) )?(?:ora )?(\d{1,2}(?::\d\d)?)\s*(?:-|pana la|la|si|to)\s*(?:ora )?(\d{1,2}(?::\d\d)?)"""
    )
    private val after = Regex("""(?:dupa|after) (?:ora )?(\d{1,2}(?::\d\d)?)""")

    // "I cannot do Saturday" on its own means the other event day, all day. Anything longer fails closed.
    private val negation = Regex("""(?:nu pot|nu sunt disponibil|not|cannot|can'?t|не могу)(?: in| в)? (sat|sun)\.?""")

    private fun normalise(raw: String) =
        // Line breaks separate clauses, so turn them into ';' before whitespace is folded away.
        fold(raw.replace(Regex("[\\r\\n]+"), ";"))
            .replace(Regex("[\u2010-\u2015\u2212]"), "-")
            .replace(Regex("""\b(\d{1,2})\.(\d\d)\b"""), "$1:$2")
            .replace(monday, "mon").replace(tuesday, "tue").replace(wednesday, "wed")
            .replace(thursday, "thu").replace(friday, "fri")
            .replace(saturday, "sat").replace(sunday, "sun")
            .replace(Regex("""(?U)\b(ambele zile|weekend|oricand|both days|anytime|выходные|оба дня)\b"""), "sat sun")
            .replace(Regex("""(mon|tue|wed|thu|fri|sat|sun)\s*(?:\+|&|si|and|и|,)\s*(mon|tue|wed|thu|fri|sat|sun)\b"""), "$1 $2")
            .replace(Regex("""(sat sun|sun sat),\s*all day"""), "$1 all day")

    private fun otherDay(text: String) =
        negation.matchEntire(text)?.let { if (it.groupValues[1] == "sat") "SUN" else "SAT" }

    /** True when the answer was only "I cannot do <day>", so the other day was assumed and needs a human check. */
    fun inferredFromNegation(raw: String) = otherDay(normalise(raw)) in hours.keys

    /** True when hours were understood but none of them covers a whole shift, so nobody can be placed. */
    fun fitsNoWholeShift(windows: List<Window>) = windows.isNotEmpty() && shifts.none { s ->
        windows.any { it.day == s.day && it.start <= s.start && it.end >= s.end }
    }

    // Fail closed on partial interpretations. Never turn a missing day into a weekend.
    fun parseAvailability(raw: String): List<Window> {
        val text = normalise(raw)
        otherDay(text)?.let { day -> return listOfNotNull(hours[day]) }
        return parseClauses(text)
    }

    private fun parseClauses(text: String): List<Window> {
        val result = mutableListOf<Window?>()
        for (part in text.split(Regex("""[,;\n]|\s+(?:si|and|и)\s+(?=mon|tue|wed|thu|fri|sat|sun)"""))) {
            if (part.isBlank()) continue
            val days = allDayTokens.findAll(part).map { it.value.uppercase() }.toSet()
            if (days.isEmpty()) return emptyList()
            val words = part.replace(Regex("""(?U)\b(mon|tue|wed|thu|fri|sat|sun|doar|only)\b"""), "")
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
