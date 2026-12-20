package com.project.volunteer.shifts.intake

import com.project.volunteer.shifts.contracts.Window
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UpdateRosterTest {
    private class MemoryIntakeStore(var snapshot: IntakeSnapshot) : IntakeStore {
        override fun requireOrganizer(event: String, actor: String) = Unit
        override fun read(event: String) = snapshot
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            snapshot = next
        }
    }

    @Test
    fun `updateRoster assigns p_ prefix, preserves skips and warnings, and normalizes contacts`() {
        val existing = PersonReview(
            personId = "p_existing",
            displayName = "Ana Test",
            email = "ana@example.com",
            phone = "+37369123456",
            age = "22",
            shirt = "M",
            notes = "",
            preferredPost = "Info",
            availability = "Sat 09:00-12:00",
            windows = listOf(Window("SAT", "09:00", "12:00")),
            sources = emptyList(),
            matches = emptyList(),
            warnings = listOf("Verificați orarul.")
        )
        val skipped = PersonReview(
            personId = "p_skip",
            displayName = "Bob Skip",
            email = "bob@example.com",
            phone = "",
            age = "25",
            shirt = "L",
            notes = "",
            preferredPost = "",
            availability = "",
            windows = emptyList(),
            sources = emptyList(),
            matches = emptyList(),
            warnings = listOf("Completați disponibilitatea.")
        )
        val store = MemoryIntakeStore(
            IntakeSnapshot(
                revision = 1,
                shifts = emptyList(),
                records = listOf(existing, skipped),
                skipped = listOf("p_skip"),
                manualSkips = setOf("p_skip")
            )
        )
        val service = ImportService(store)

        val result = service.updateRoster(
            "E1",
            "owner",
            UpdateRosterRequest(
                listOf(
                    ManualPersonInput(
                        personId = "p_existing",
                        displayName = "Ana Updated",
                        email = "  ANA@EXAMPLE.COM ",
                        phone = "069 123 456"
                    ),
                    ManualPersonInput(
                        personId = "p_skip",
                        displayName = "Bob Skip",
                        email = "bob@example.com"
                    ),
                    ManualPersonInput(
                        displayName = "New Manual",
                        email = "new@example.com",
                        phone = "+37369999888"
                    )
                )
            )
        )

        val added = result.first { it.displayName == "New Manual" }
        assertTrue(added.personId.startsWith("p_"), "Expected p_ prefix, got ${added.personId}")
        assertEquals("ana@example.com", store.snapshot.records.first { it.personId == "p_existing" }.email)
        assertEquals("+37369123456", store.snapshot.records.first { it.personId == "p_existing" }.phone)
        assertEquals(listOf("Verificați orarul."), store.snapshot.records.first { it.personId == "p_existing" }.warnings)
        assertEquals(listOf("p_skip"), store.snapshot.skipped)
        assertEquals(setOf("p_skip"), store.snapshot.manualSkips)
    }

    @Test
    fun `updateRoster rejects invalid and duplicate contacts`() {
        val store = MemoryIntakeStore(IntakeSnapshot(revision = 1))
        val service = ImportService(store)

        assertThrows(IntakeError::class.java) {
            service.updateRoster(
                "E1",
                "owner",
                UpdateRosterRequest(listOf(ManualPersonInput(displayName = "Bad Email", email = "not-an-email")))
            )
        }

        assertThrows(IntakeError::class.java) {
            service.updateRoster(
                "E1",
                "owner",
                UpdateRosterRequest(
                    listOf(
                        ManualPersonInput(displayName = "One", email = "dup@example.com"),
                        ManualPersonInput(displayName = "Two", email = "DUP@example.com")
                    )
                )
            )
        }
    }
}
