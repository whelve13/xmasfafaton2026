package com.project.volunteer.shifts.intake

import java.util.UUID

// The same submitted answers, wherever the row sits in the file. Data classes compare structurally.
internal fun Signup.content() = copy(row = 0)
internal fun sameSources(a: List<Signup>, b: List<Signup>) =
    a.size == b.size && a.map(Signup::content).groupingBy { it }.eachCount() ==
        b.map(Signup::content).groupingBy { it }.eachCount()

// A sign-up without any usable contact has nothing to match on. It takes back the id of a stored record with
// identical answers, so corrections stay attached when its row moves. A physical row never links two different
// people: if the row-derived id already belongs to a stored record, a fresh deterministic id is used.
internal fun reconcileAnonymous(
    people: List<PersonReview>, anonymous: Map<Signup, List<String>>, stored: Set<String>, eventId: String
): List<PersonReview> {
    fun lonely(p: PersonReview) = p.sources.all { it.keys().isEmpty() }
    val pool = anonymous.mapValues { ArrayDeque(it.value) }
    val used = people.filterNot(::lonely).map { it.personId }.toMutableSet()
    val matched = people.map { p ->
        if (lonely(p)) pool[p.sources.single().content()]?.removeFirstOrNull()?.takeIf(used::add) else null
    }
    return people.mapIndexed { index, p ->
        var id = matched[index] ?: p.personId
        if (matched[index] == null && lonely(p)) {
            var n = 0
            while (id in used || id in stored)
                id = "p_" + UUID.nameUUIDFromBytes("$eventId|row:${p.sources.single().row}|${++n}".toByteArray())
            used += id
        }
        if (id == p.personId) p else p.copy(personId = id)
    }
}

internal fun validAge(value: String) = value.trim().takeIf { it.toIntOrNull() in 1..MAX_AGE }

// Unusable optional values never block a row; say which ones were ignored, without echoing them.
internal fun ignoredValues(row: CsvRow) = buildList {
    if (row["email"].isNotBlank() && emailKey(row["email"]) == null) add("Email invalid. Valoarea a fost ignorată.")
    if (row["phone"].isNotBlank() && phoneKey(row["phone"]) == null) add("Telefon invalid. Valoarea a fost ignorată.")
    if (row["age"].isNotBlank() && validAge(row["age"]) == null) add("Vârstă invalidă. Valoarea a fost ignorată.")
}
