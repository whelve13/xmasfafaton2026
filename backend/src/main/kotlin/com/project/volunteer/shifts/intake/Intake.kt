package com.project.volunteer.shifts.intake

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class Signup(
    val row: Int, val timestamp: String, val name: String, val email: String,
    val phone: String, val age: String, val availability: String, val preferredPost: String,
    val shirt: String, val notes: String
)
data class PersonReview(
    val personId: String, val displayName: String, val email: String, val phone: String,
    val age: String, val shirt: String, val notes: String, val preferredPost: String,
    val availability: String, val windows: List<Window>, val sources: List<Signup>,
    val matches: List<String>, val warnings: List<String>
)
data class Counts(val rows: Int, val identities: Int, val merged: Int, val shifts: Int, val review: Int)
data class IntakeDraft(
    val people: List<PersonReview>, val shifts: List<IntakeShift>, val issues: List<Issue>, val counts: Counts,
    val parseIssues: List<Issue> = issues
)

private val mail = Regex("""[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+""")
internal fun emailKey(value: String) = value.trim().lowercase().takeIf { mail.matches(it) }
internal fun phoneKey(value: String): String? {
    val number = value.replace(Regex("""[\s\u00a0().-]"""), "").replace(Regex("^00(?=[1-9])"), "+")
    return when {
        number.matches(Regex("""0[1-9]\d{7}""")) -> "+373" + number.drop(1)
        // Moldovan numbers written without the leading 0 or the country code, such as 69502557.
        number.matches(Regex("""[1-9]\d{7}""")) -> "+373$number"
        number.matches(Regex("""\+?373[1-9]\d{7}""")) -> "+" + number.removePrefix("+")
        number.startsWith("+373") -> null
        number.matches(Regex("""\+[1-9]\d{7,14}""")) -> number
        else -> null
    }
}
internal fun Signup.keys() = listOfNotNull(emailKey(email), phoneKey(phone))

// Union contact links before selecting values so a later row can bridge two groups.
private fun mergePeople(rows: List<Signup>): Collection<List<Signup>> {
    val parent = IntArray(rows.size) { it }
    fun root(index: Int): Int {
        var n = index
        while (parent[n] != n) {
            parent[n] = parent[parent[n]]
            n = parent[n]
        }
        return n
    }
    val owner = mutableMapOf<String, Int>()
    rows.forEachIndexed { i, row ->
        row.keys().forEach { key ->
            val other = owner.putIfAbsent(key, i)
            if (other != null) parent[root(i)] = root(other)
        }
    }
    return rows.indices.groupBy({ root(it) }, rows::get).values
}

private fun availabilityChanged(rows: List<Signup>, parser: Availability): Boolean {
    val choices = rows.map { it.availability }.filter(String::isNotBlank)
    return choices.distinctBy { parser.parseAvailability(it).takeIf(List<Window>::isNotEmpty) ?: fold(it) }.size > 1
}

private fun historyWarnings(
    rows: List<Signup>, parser: Availability, times: Map<Signup, LocalDateTime?>
) = buildList {
    if (rows.map { fold(it.name) }.filter(String::isNotBlank).distinct().size > 1) add("Nume diferite.")
    if (availabilityChanged(rows, parser)) add("Disponibilitate modificată. Verificați ultima valoare.")
    if (rows.any { it.timestamp.isNotBlank() && times[it] == null }) add("Dată nevalidă.")
}

private fun review(group: List<Signup>, parser: Availability,
    posts: Set<String>, eventId: String, known: Map<String, String>, monthFirst: Boolean): PersonReview {
    val times = group.associateWith { timestamp(it.timestamp, monthFirst) }
    val rows = group.sortedWith(compareByDescending<Signup> { times[it] }.thenByDescending { it.row })
    fun newest(field: (Signup) -> String) = rows.firstNotNullOfOrNull { field(it).takeIf(String::isNotBlank) }.orEmpty()
    val keys = rows.flatMap { it.keys() }
    val id = personId(keys, known, eventId, rows.first().row)
    val repeated = keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    val matches = repeated.map { if (it.startsWith("+")) "telefon" else "email" }.distinct()
    val raw = newest(Signup::availability)
    val windows = parser.parseAvailability(raw)
    val name = displayName(rows.map { it.name })
    val post = newest(Signup::preferredPost)
    val warnings = buildList {
        addAll(blockingWarnings(name, keys.isNotEmpty(), windows.isNotEmpty()))
        addAll(historyWarnings(rows, parser, times))
        if (post.isNotEmpty() && fold(post) !in posts) add("Post necunoscut. Preferința va fi ignorată.")
        if (parser.inferredFromNegation(raw)) add(WARN_INFERRED_DAY)
        if (parser.fitsNoWholeShift(windows)) add(WARN_NO_WHOLE_SHIFT)
        if (newest { validAge(it.age).orEmpty() }.toIntOrNull()?.let { it < MINOR_AGE } == true) add(WARN_MINOR)
    }
    return PersonReview(
        id, name,
        newest { emailKey(it.email).orEmpty() }, newest { phoneKey(it.phone).orEmpty() },
        newest { validAge(it.age).orEmpty() }, newest(Signup::shirt), newest(Signup::notes),
        post.takeIf { fold(it) in posts }.orEmpty(), raw, windows, rows, matches, warnings
    )
}

private fun personId(keys: List<String>, known: Map<String, String>, eventId: String, row: Int): String {
    val previous = keys.mapNotNull(known::get).distinct()
    if (previous.size > 1) throw IntakeError("IDENTITY_CONFLICT",
        "Două identități existente se suprapun. Verificați rândul " + row, CONFLICT)
    previous.singleOrNull()?.let { return it }
    val key = keys.filter { it.contains('@') }.minOrNull() ?: keys.minOrNull() ?: "row:$row"
    return "p_" + UUID.nameUUIDFromBytes("$eventId|$key".toByteArray())
}

internal fun parseSignups(volunteers: ByteArray, issues: MutableList<Issue>) =
    readCsv(volunteers, "volunteers", issues).map {
        ignoredValues(it).forEach { message -> issues += Issue("volunteers", it.line, message) }
        Signup(it.line, it["timestamp"], it["name"], it["email"], it["phone"], it["age"],
            it["availability"], it["preferred post"], it["shirt"], it["notes"])
    }

internal fun prepare(
    volunteers: ByteArray, shifts: ByteArray, known: Map<String, String> = emptyMap(), eventId: String = "E-DEMO",
    anonymous: Map<Signup, List<String>> = emptyMap(), stored: Set<String> = emptySet()
): IntakeDraft {
    val issues = mutableListOf<Issue>()
    val slots = parseShifts(readCsv(shifts, "shifts", issues), issues)
    if (slots.isEmpty()) invalid("Nu există ture valide. Verificați ziua, orele, ID-ul și capacitatea.")
    val rows = parseSignups(volunteers, issues)
    if (rows.isEmpty()) invalid("Nu există înscrieri valide. Verificați rândurile și ghilimelele.")
    val parser = Availability(slots)
    val monthFirst = monthFirstSheet(rows)
    val posts = slots.map { fold(it.post) }.toSet()
    val people = reconcileAnonymous(
        mergePeople(rows).map { review(it, parser, posts, eventId, known, monthFirst) }, anonymous, stored, eventId)
    if (people.distinctBy { it.personId }.size != people.size)
        invalid("O identitate existentă apare în grupuri separate. Verificați contactele.")
    val parseIssues = issues.toList()
    val allIssues = parseIssues + reviewIssues(people)
    val count = people.count { it.email.isNotBlank() || it.phone.isNotBlank() }
    return IntakeDraft(people, slots, allIssues, Counts(rows.size, count, rows.size - people.size,
        slots.size, people.count { it.warnings.isNotEmpty() }), parseIssues)
}
