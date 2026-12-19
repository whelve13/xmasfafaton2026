package com.project.volunteer.shifts.intake

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.ReviewFlag

private const val MAX_AGE = 120

internal fun PersonReview.toPerson(skipped: Boolean = false): Person {
    val flags = buildList {
        if (email.isBlank() && phone.isBlank())
            add(ReviewFlag("MISSING_CONTACT", "Lipsește un contact valid.", "email"))
        if (displayName.isBlank()) add(ReviewFlag("MISSING_NAME", "Lipsește numele.", "displayName"))
        if (windows.isEmpty()) add(ReviewFlag("UNKNOWN_AVAILABILITY", "Confirmați disponibilitatea.", "windows"))
        if (skipped && isEmpty()) add(ReviewFlag("SKIPPED", "Omis la import."))
    }
    return Person(
        personId, displayName, preferredPost.ifEmpty { null }, windows.takeIf { flags.isEmpty() }.orEmpty(),
        email.ifEmpty { null }, phone.ifEmpty { null }, age.toIntOrNull()?.takeIf { it in 1..MAX_AGE },
        notes.ifEmpty { null }, sources.map { it.row }.sorted(), flags
    )
}
