package com.project.volunteer.shifts.intake

import java.net.HttpURLConnection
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
data class ManualPersonInput(
    val personId: String? = null,
    val displayName: String = "",
    val email: String? = null,
    val phone: String? = null,
    val preferredPost: String? = null,
    val shirtSize: String? = null,
    val notes: String? = null,
    val age: Int? = null,
    val windows: List<Window>? = null
)
data class UpdateRosterRequest(val people: List<ManualPersonInput> = emptyList())
data class ImportResult(val revision: Long, val imported: Int, val added: Int, val skipped: Int, val shifts: Int)
data class IntakePreview(
    val previewId: String, val revision: Long, val expiresAt: Long,
    val previouslySkipped: List<String>, val people: List<PersonReview>, val shifts: List<IntakeShift>,
    val issues: List<Issue>, val counts: Counts
)

data class IntakeSnapshot(
    val revision: Long = 0, val shifts: List<IntakeShift> = emptyList(),
    val records: List<PersonReview> = emptyList(), val skipped: List<String> = emptyList(),
    // Organizer decisions that must outlive a schedule change. Everything else is recomputed on reimport.
    val manualWindows: Set<String> = emptySet(), val manualSkips: Set<String> = emptySet()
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

internal fun planExists(current: Long): Nothing = throw IntakeError("PLAN_EXISTS",
    "Importul nu mai poate fi modificat, deoarece există deja un plan (alocări, prezență sau program publicat). " +
        "Datele existente au fost păstrate.", CONFLICT, current)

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
    // Hours typed by the organizer replace what was guessed, so the guess-related notes no longer apply.
    val stale = if (change.windows != null) setOf(WARN_INFERRED_DAY, WARN_NO_WHOLE_SHIFT) else emptySet()
    val updatedWarnings = blockingWarnings(name, hasContact, merged.isNotEmpty()) +
        warnings.filterNot { it in BLOCKING_WARNINGS || it in stale }
    return copy(displayName = name, email = cleanEmail, phone = cleanPhone,
        windows = merged, warnings = updatedWarnings)
}

// Capacity changes do not alter how availability or preferred posts are read; hours and posts do.
private fun sameAvailabilityBasis(a: List<IntakeShift>, b: List<IntakeShift>): Boolean {
    fun basis(list: List<IntakeShift>) = list.groupBy { it.day }
        .mapValues { (_, items) -> items.minOf { it.start } to items.maxOf { it.end } } to
        list.map { fold(it.post) }.toSet()
    return basis(a) == basis(b)
}

// Shift hours or posts changed but the answers did not. Keep the organizer's name, contact and skip edits,
// follow the new hours for availability that was parsed, and leave availability the organizer set by hand alone.
private fun rebase(saved: PersonReview, fresh: PersonReview, manualWindows: Boolean): PersonReview {
    val windows = if (manualWindows) saved.windows else fresh.windows
    val hasContact = saved.email.isNotBlank() || saved.phone.isNotBlank()
    return saved.copy(sources = fresh.sources, windows = windows, preferredPost = fresh.preferredPost,
        warnings = blockingWarnings(saved.displayName, hasContact, windows.isNotEmpty()) +
            fresh.warnings.filterNot { it in BLOCKING_WARNINGS })
}

class ImportService(
    private val store: IntakeStore,
    private val clock: Clock = Clock.systemUTC(),
    private val aiClient: AiAvailabilityClient? = null,
    private val portalSync: PortalEnrollmentSync = PortalEnrollmentSync.NONE
) {
    private data class Pending(
        val event: String, val actor: String, val preview: IntakePreview, val manualWindows: Set<String>
    )
    private val pending = linkedMapOf<String, Pending>()

    fun preview(event: String, actor: String, volunteers: ByteArray, shifts: ByteArray): IntakePreview {
        store.requireOrganizer(event, actor)
        val state = store.read(event)
        val anonymous = state.records.filter { r -> r.sources.singleOrNull()?.keys()?.isEmpty() == true }
            .groupBy({ it.sources.single().content() }, { it.personId })
        val draft = prepare(volunteers, shifts, state.contacts(), event, anonymous,
            state.records.map { it.personId }.toSet())
        val old = state.records.associateBy { it.personId }
        // Preserve organizer corrections while the submitted answers are unchanged. Physical row numbers
        // are not part of the answers, so a re-ordered file keeps its corrections and gets the new rows.
        val sameEvent = sameAvailabilityBasis(state.shifts, draft.shifts)
        val reused = mutableSetOf<String>()
        val people = draft.people.map { p ->
            val saved = old[p.personId]
            if (saved != null && sameSources(saved.sources, p.sources)) {
                reused += p.personId
                if (sameEvent) saved.copy(sources = p.sources)
                else rebase(saved, p, saved.personId in state.manualWindows)
            } else p
        }
        // Only explicit organizer skips carry over; automatic exclusions are re-evaluated every time.
        val retainedSkips = people.map { it.personId }.filter { it in reused && it in state.manualSkips }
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
            pending[preview.previewId] = Pending(event, actor, preview, state.manualWindows intersect reused)
        }
        return preview
    }

    fun commit(event: String, actor: String, request: CommitRequest): ImportResult {
        store.requireOrganizer(event, actor)
        val active = activePreview(event, actor, request.previewId)
        val preview = active.preview
        val state = store.read(event)
        if (preview.revision != request.expectedRevision || state.revision != preview.revision) conflict(state.revision)
        val next = applyEdits(active, request.corrections)
        val before = state.roster().map { it.personId }.toSet()
        val added = next.roster().count { it.personId !in before }
        val changed = state != next
        if (changed) {
            try {
                store.save(event, state.revision, next.copy(revision = state.revision + 1))
            } catch (error: IntakeError) {
                if (error.code != "STALE_REVISION") throw error
                val current = store.read(event).revision
                // Same revision but the save was refused: assignments, attendance or a publication exist.
                if (current == state.revision) planExists(current)
                conflict(current)
            }
        }
        portalSync.sync(event)
        return ImportResult(state.revision + (if (changed) 1 else 0), next.roster().size,
            added, next.skipped.size, preview.shifts.size)
    }

    // Read-only: the CSV of problems found in the organizer's own, still valid preview.
    fun issuesReport(event: String, actor: String, previewId: String): ByteArray {
        store.requireOrganizer(event, actor)
        return issuesCsv(activePreview(event, actor, previewId).preview)
    }

    // Read-only preview helper: runs AI analysis on unclear availability texts without persisting changes.
    fun suggestAvailability(event: String, actor: String, previewId: String): AiSuggestResponse {
        store.requireOrganizer(event, actor)
        val preview = activePreview(event, actor, previewId).preview
        val client = aiClient ?: throw IntakeError(
            "AI_UNAVAILABLE",
            "Asistentul AI nu este activat pe acest mediu.",
            HttpURLConnection.HTTP_UNAVAILABLE
        )
        return suggestForPreview(preview.people, preview.shifts, client)
    }

    private fun activePreview(event: String, actor: String, previewId: String): Pending {
        val cached = synchronized(pending) { pending[previewId] }
        val valid = cached?.takeIf { it.event == event && it.actor == actor }
        if (valid == null || valid.preview.expiresAt <= clock.millis()) {
            throw IntakeError("EXPIRED", "Previzualizarea a expirat. Încărcați din nou fișierele.", CONFLICT)
        }
        return valid
    }

    fun currentPeople(event: String, actor: String): List<com.project.volunteer.shifts.contracts.Person> {
        store.requireOrganizer(event, actor)
        portalSync.sync(event)
        return store.read(event).people()
    }

    fun currentShifts(event: String, actor: String): List<IntakeShift> {
        store.requireOrganizer(event, actor)
        return store.read(event).shifts
    }

    fun updateRoster(
        event: String,
        actor: String,
        request: UpdateRosterRequest
    ): List<com.project.volunteer.shifts.contracts.Person> {
        store.requireOrganizer(event, actor)
        val current = store.read(event)
        val existingById = current.records.associateBy { it.personId }
        val updatedRecords = request.people.mapIndexed { idx, item ->
            val cleanName = item.displayName.trim()
            if (cleanName.isBlank()) invalid("Completați numele pentru fiecare voluntar.")
            val rawEmail = item.email?.trim().orEmpty()
            val rawPhone = item.phone?.trim().orEmpty()
            checkContacts(rawEmail, rawPhone)
            val cleanEmail = emailKey(rawEmail).orEmpty()
            val cleanPhone = phoneKey(rawPhone).orEmpty()
            val cleanPost = item.preferredPost?.trim().orEmpty()
            val cleanNotes = item.notes?.trim().orEmpty()
            val cleanShirt = item.shirtSize?.trim()?.uppercase().orEmpty()
            val cleanAge = item.age?.takeIf { it in 1..MAX_AGE }?.toString().orEmpty()
            val existing = item.personId?.let { existingById[it] }
            val windows = item.windows ?: existing?.windows ?: emptyList()
            val personId = existing?.personId ?: "p_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val sources = if (existing != null) {
                if (cleanShirt.isNotEmpty() && existing.sources.isNotEmpty()) {
                    existing.sources.dropLast(1) + existing.sources.last().copy(shirt = cleanShirt)
                } else {
                    existing.sources
                }
            } else {
                listOf(
                    Signup(
                        row = idx + 1, timestamp = "", name = cleanName, email = cleanEmail,
                        phone = cleanPhone, age = cleanAge, availability = "",
                        preferredPost = cleanPost, shirt = cleanShirt, notes = cleanNotes
                    )
                )
            }
            PersonReview(
                personId = personId,
                displayName = cleanName,
                email = cleanEmail,
                phone = cleanPhone,
                age = cleanAge,
                shirt = cleanShirt,
                notes = cleanNotes,
                preferredPost = cleanPost,
                availability = existing?.availability.orEmpty(),
                windows = windows,
                sources = sources,
                matches = existing?.matches.orEmpty(),
                warnings = existing?.warnings.orEmpty()
            )
        }
        val next = IntakeSnapshot(
            revision = current.revision + 1,
            shifts = current.shifts,
            records = updatedRecords,
            skipped = current.skipped.filter { id -> updatedRecords.any { it.personId == id } },
            manualWindows = current.manualWindows,
            manualSkips = current.manualSkips.filter { id -> updatedRecords.any { it.personId == id } }.toSet()
        )
        next.contacts()
        store.save(event, current.revision, next)
        return next.people()
    }

    private fun applyEdits(active: Pending, corrections: List<Correction>): IntakeSnapshot {
        val preview = active.preview
        val edits = corrections.associateBy { it.personId }
        val ids = preview.people.map { it.personId }.toSet()
        if (edits.size != corrections.size || !ids.containsAll(edits.keys))
            invalid("Corecții necunoscute sau repetate.")
        val records = preview.people.map { it.correct(edits[it.personId]) }
        val before = preview.people.associateBy { it.personId }
        // The frontend echoes windows it did not touch, so only a changed interval counts as a manual one.
        fun reshaped(r: PersonReview) = edits[r.personId]?.windows != null && r.windows != before[r.personId]?.windows
        val manualWindows = records.filter { it.personId in active.manualWindows || reshaped(it) }
            .map { it.personId }.toSet()
        val manualSkips = records.map { it.personId }
            .filter { edits[it]?.skip ?: (it in preview.previouslySkipped) }.toSet()
        val skipped = records.filter {
            it.personId in manualSkips || it.displayName.isBlank() ||
                (it.email.isBlank() && it.phone.isBlank()) || it.windows.isEmpty()
        }.map { it.personId }
        if (skipped.size == records.size) invalid("Nu există voluntari disponibili. Corectați cel puțin un rând.")
        val next = IntakeSnapshot(preview.revision, preview.shifts, records, skipped, manualWindows, manualSkips)
        next.contacts()
        return next
    }
}
