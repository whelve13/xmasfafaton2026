package com.project.volunteer.shifts.intake

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.ReviewFlag

internal const val MAX_AGE = 120

internal const val WARN_MISSING_NAME = "Completați numele."
internal const val WARN_MISSING_CONTACT = "Adăugați un email sau telefon valid."
internal const val WARN_MISSING_AVAILABILITY = "Precizați ziua și orele disponibile."
internal val BLOCKING_WARNINGS = setOf(WARN_MISSING_NAME, WARN_MISSING_CONTACT, WARN_MISSING_AVAILABILITY)

internal fun blockingWarnings(name: String, hasContact: Boolean, hasWindows: Boolean): List<String> = buildList {
    if (name.isBlank()) add(WARN_MISSING_NAME)
    if (!hasContact) add(WARN_MISSING_CONTACT)
    if (!hasWindows) add(WARN_MISSING_AVAILABILITY)
}

internal fun reviewIssues(people: List<PersonReview>): List<Issue> =
    people.flatMap { person ->
        person.toPerson().review.map { Issue("volunteers", person.rowFor(it.code), it.message) }
    }

// Point at the sign-up that supplied the unclear availability; other flags concern the merged record.
private fun PersonReview.rowFor(code: String) =
    (if (code == "UNKNOWN_AVAILABILITY") sources.firstOrNull { it.availability.isNotBlank() } else null)
        .let { (it ?: sources.first()).row }

// Rows come newest first. Prefer the newest name written in normal case; a shouting or all-lowercase sheet entry
// is only used when nothing better exists, and then it is capitalised word by word.
internal fun displayName(namesNewestFirst: List<String>): String {
    val names = namesNewestFirst.map { it.trim().replace(Regex("\\s+"), " ") }.filter(String::isNotEmpty)
    val proper = names.firstOrNull { it != it.uppercase() && it != it.lowercase() }
    if (proper != null) return proper
    return names.firstOrNull().orEmpty().lowercase().split(' ').joinToString(" ") { word ->
        word.split('-').joinToString("-") { part -> part.replaceFirstChar(Char::uppercaseChar) }
    }
}

private val VALID_SHIRT_SIZES = setOf("XS", "S", "M", "L", "XL", "XXL")

private fun normalizeShirtSize(raw: String?): String? =
    raw?.trim()?.uppercase()?.takeIf { it in VALID_SHIRT_SIZES }

internal fun PersonReview.toPerson(skipped: Boolean = false): Person {
    val flags = buildList {
        if (email.isBlank() && phone.isBlank())
            add(ReviewFlag("MISSING_CONTACT", "Lipsește un contact valid.", "email"))
        if (displayName.isBlank()) add(ReviewFlag("MISSING_NAME", "Lipsește numele.", "displayName"))
        if (windows.isEmpty()) add(ReviewFlag("UNKNOWN_AVAILABILITY", "Confirmați disponibilitatea.", "windows"))
        if (skipped && isEmpty()) add(ReviewFlag("SKIPPED", "Omis la import."))
    }
    val latestShirt = sources.asReversed().firstNotNullOfOrNull { normalizeShirtSize(it.shirt) }
    return Person(
        personId, displayName, preferredPost.ifEmpty { null }, windows.takeIf { flags.isEmpty() }.orEmpty(),
        email.ifEmpty { null }, phone.ifEmpty { null }, age.toIntOrNull()?.takeIf { it in 1..MAX_AGE },
        notes.ifEmpty { null }, sources.map { it.row }.sorted(), flags, latestShirt
    )
}
