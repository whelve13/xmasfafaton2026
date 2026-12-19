package com.project.volunteer.shifts.intake

import java.time.Clock
import java.util.UUID

private const val MAX_NAME = 200
private const val MAX_EMAIL = 320
private const val MAX_PHONE = 80
private const val MAX_WINDOWS = 24
private const val CACHE_LIMIT = 24

data class Correction(
    val personId: String, val displayName: String? = null, val email: String? = null,
    val phone: String? = null, val windows: List<Window>? = null, val skip: Boolean = false
)
data class CommitRequest(val previewId: String, val expectedRevision: Long,
    val corrections: List<Correction> = emptyList())
data class ImportResult(val revision: Long, val imported: Int, val added: Int, val skipped: Int, val shifts: Int)
data class IntakePreview(
    val previewId: String, val revision: Long, val expiresAt: Long,
    val previouslySkipped: List<String>, val people: List<PersonReview>, val shifts: List<IntakeShift>,
    val issues: List<Issue>, val counts: Counts
)

data class IntakeSnapshot(
    val revision: Long = 0, val shifts: List<IntakeShift> = emptyList(),
    val records: List<PersonReview> = emptyList(), val skipped: List<String> = emptyList()
) {
    fun people() = records.map { it.toPerson(it.personId in skipped) }
    fun roster() = people().filter { it.windows.isNotEmpty() }

    fun contacts(): Map<String, String> = buildMap {
        for (p in records) {
            val keys = p.sources.flatMap(Signup::keys) + listOfNotNull(emailKey(p.email), phoneKey(p.phone))
            for (key in keys) {
                val prior = put(key, p.personId)
                if (prior != null && prior != p.personId)
                    invalid("Acest contact este deja folosit. Verificați duplicatele.")
            }
        }
    }
}

interface IntakeStore {
    fun requireOrganizer(event: String, actor: String)
    fun read(event: String): IntakeSnapshot
    fun save(event: String, expected: Long, next: IntakeSnapshot)
}

internal fun conflict(current: Long? = null): Nothing = throw IntakeError("STALE_REVISION",
    "Datele s-au schimbat sau există deja alocări. Reîncărcați programul înainte de import.", CONFLICT, current)

private fun checkContacts(address: String, number: String) {
    if (address.length > MAX_EMAIL || number.length > MAX_PHONE) invalid("Contact prea lung.")
    if (address.isNotEmpty() && emailKey(address) == null) invalid("Verificați adresa de email.")
    if (number.isNotEmpty() && phoneKey(number) == null) invalid("Verificați numărul de telefon.")
}

private fun invalidWindow(w: Window) = w.day !in setOf("SAT", "SUN") ||
    clock(w.start) != w.start || clock(w.end) != w.end || w.start >= w.end

private fun PersonReview.correct(change: Correction?): PersonReview {
    if (change == null) return this
    val name = change.displayName?.trim() ?: displayName
    if (name.length > MAX_NAME && name != displayName) invalid("Numele este prea lung.")
    val address = change.email?.trim() ?: email
    val number = change.phone?.trim() ?: phone
    checkContacts(address, number)
    val intervals = change.windows ?: windows
    if (intervals.size > MAX_WINDOWS || intervals.any(::invalidWindow)) invalid("Verificați ziua și intervalul orar.")
    val cleanEmail = emailKey(address).orEmpty()
    val cleanPhone = phoneKey(number).orEmpty()
    val merged = mergeWindows(intervals)
    val hasContact = cleanEmail.isNotBlank() || cleanPhone.isNotBlank()
    val updatedWarnings = blockingWarnings(name, hasContact, merged.isNotEmpty()) +
        warnings.filterNot { it in BLOCKING_WARNINGS }
    return copy(displayName = name, email = cleanEmail, phone = cleanPhone,
        windows = merged, warnings = updatedWarnings)
}

class ImportService(private val store: IntakeStore, private val clock: Clock = Clock.systemUTC()) {
    private data class Pending(val event: String, val actor: String, val preview: IntakePreview)
    private val pending = linkedMapOf<String, Pending>()

    fun preview(event: String, actor: String, volunteers: ByteArray, shifts: ByteArray): IntakePreview {
        store.requireOrganizer(event, actor)
        val state = store.read(event)
        val draft = prepare(volunteers, shifts, state.contacts(), event)
        val old = state.records.associateBy { it.personId }
        // Preserve organizer corrections when the same source data is uploaded again.
        val people = draft.people.map { p ->
            val saved = old[p.personId]
            if (saved != null && saved.sources == p.sources && state.shifts == draft.shifts) saved else p
        }
        val retainedSkips = people.filter { it.personId in state.skipped && old[it.personId] == it &&
            it.windows.isNotEmpty() && (it.email.isNotBlank() || it.phone.isNotBlank()) && it.displayName.isNotBlank()
        }.map { it.personId }
        val counts = Counts(
            rows = draft.counts.rows,
            identities = people.count { it.email.isNotBlank() || it.phone.isNotBlank() },
            merged = draft.counts.merged,
            shifts = draft.shifts.size,
            review = people.count { it.warnings.isNotEmpty() }
        )
        val resolvedIssues = draft.parseIssues + reviewIssues(people)
        val now = clock.millis()
        val preview = IntakePreview(UUID.randomUUID().toString(), state.revision, now + 900_000,
            retainedSkips, people, draft.shifts, resolvedIssues, counts)
        synchronized(pending) {
            pending.values.removeIf { it.preview.expiresAt <= now }
            if (pending.size >= CACHE_LIMIT) pending.remove(pending.keys.first())
            pending[preview.previewId] = Pending(event, actor, preview)
        }
        return preview
    }

    fun commit(event: String, actor: String, request: CommitRequest): ImportResult {
        store.requireOrganizer(event, actor)
        val preview = activePreview(event, actor, request)
        val state = store.read(event)
        if (preview.revision != request.expectedRevision || state.revision != preview.revision) conflict(state.revision)
        val next = applyEdits(preview, request.corrections)
        val before = state.roster().map { it.personId }.toSet()
        val added = next.roster().count { it.personId !in before }
        val changed = state != next
        if (changed) {
            try {
                store.save(event, state.revision, next.copy(revision = state.revision + 1))
            } catch (error: IntakeError) {
                if (error.code == "STALE_REVISION") conflict(store.read(event).revision)
                throw error
            }
        }
        return ImportResult(state.revision + (if (changed) 1 else 0), next.roster().size,
            added, next.skipped.size, preview.shifts.size)
    }

    private fun activePreview(event: String, actor: String, request: CommitRequest): IntakePreview {
        val cached = synchronized(pending) { pending[request.previewId] }
        val valid = cached?.takeIf { it.event == event && it.actor == actor }
        if (valid == null || valid.preview.expiresAt <= clock.millis()) {
            throw IntakeError("EXPIRED", "Previzualizarea a expirat. Încărcați din nou fișierele.", CONFLICT)
        }
        return valid.preview
    }

    private fun applyEdits(preview: IntakePreview, corrections: List<Correction>): IntakeSnapshot {
        val edits = corrections.associateBy { it.personId }
        val ids = preview.people.map { it.personId }.toSet()
        if (edits.size != corrections.size || !ids.containsAll(edits.keys))
            invalid("Corecții necunoscute sau repetate.")
        val records = preview.people.map { it.correct(edits[it.personId]) }
        val skipped = records.filter {
            (edits[it.personId]?.skip ?: (it.personId in preview.previouslySkipped)) || it.displayName.isBlank() ||
                (it.email.isBlank() && it.phone.isBlank()) || it.windows.isEmpty()
        }.map { it.personId }
        if (skipped.size == records.size) invalid("Nu există voluntari disponibili. Corectați cel puțin un rând.")
        val next = IntakeSnapshot(preview.revision, preview.shifts, records, skipped)
        next.contacts()
        return next
    }
}
