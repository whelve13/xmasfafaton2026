package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Person

private const val FALLBACK = "Volunteer"
private const val MAX_LABEL = 40
private const val MAX_DIGITS = 4

private fun words(name: String) = name.replace(Regex("""\p{Cntrl}"""), " ").split(Regex("""[\s,]+"""))
    .map { it.trim('.', ';', ':') }.filter { it.isNotEmpty() }

// A name that holds a contact by mistake must never become a public label.
private fun leaks(text: String) = '@' in text || text.count { it.isDigit() } > MAX_DIGITS

private fun first(name: String) = words(name).firstOrNull()?.takeUnless { leaks(name) }?.take(MAX_LABEL) ?: FALLBACK

private fun initial(name: String) =
    words(name).drop(1).lastOrNull()?.takeUnless { leaks(name) }?.first()?.uppercaseChar()

// First names for public and roster views. People who share one get a last initial, then a number.
// Stable across calls because the people are ordered by id.
internal fun safeLabels(people: Collection<Person>): Map<String, String> {
    val ordered = people.sortedBy { it.personId }
    val base = ordered.associate { it.personId to first(it.displayName) }
    val shared = base.values.groupingBy { it.lowercase() }.eachCount().filterValues { it > 1 }.keys
    val stage = ordered.associate { p ->
        val name = base.getValue(p.personId)
        p.personId to if (name.lowercase() in shared) initial(p.displayName)?.let { "$name $it." } ?: name else name
    }
    val seen = mutableMapOf<String, Int>()
    val counts = stage.values.groupingBy { it.lowercase() }.eachCount()
    return ordered.associate { p ->
        val label = stage.getValue(p.personId)
        val n = seen.merge(label.lowercase(), 1, Int::plus) ?: 1
        p.personId to if ((counts[label.lowercase()] ?: 1) > 1) "$label #$n" else label
    }
}
