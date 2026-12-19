package com.project.volunteer.shifts.intake

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DuplicateDetectionTest {
    private val shifts = """ID,Zi,Început,Sfârșit,Post,Minim,Maxim
        |A,Sâmbătă,08:00,20:00,Info,0,2
        |B,Duminică,08:00,23:00,Info,1,3""".trimMargin().toByteArray()
    private val header = "timestamp,name,email,phone,availability\n"
    private fun draft(vararg rows: String, event: String = "e") =
        prepare((header + rows.joinToString("\n")).toByteArray(), shifts, eventId = event)

    @Test fun emailCaseAndWhitespaceMerge() {
        val d = draft("2026-11-20 09:00,A,Ana@Example.TEST,,sat", "2026-11-20 10:00,A,  ana@example.test  ,,sat")
        assertEquals(1, d.people.size)
        assertEquals("ana@example.test", d.people.single().email)
        assertEquals(1, d.counts.merged)
    }

    @Test fun moldovanPhoneFormatsShareOneKey() {
        val variants = listOf("069123456", "069 123 456", "069-123-456", "(069) 123 456", "+37369123456",
            "+373 69 123 456", "+373-69-123-456", "37369123456", "0037369123456", "069\u00a0123\u00a0456")
        for (v in variants) assertEquals("+37369123456", phoneKey(v), v)
        assertEquals("+37322123456", phoneKey("022 123 456"))
        val d = draft(*variants.mapIndexed { i, v -> "2026-11-20 09:0${i % 10},N$i,,\"$v\",sat" }.toTypedArray())
        assertEquals(1, d.people.size)
    }

    @Test fun internationalNumbersAreKeptAndInvalidOnesIgnored() {
        assertEquals("+12025550101", phoneKey("+1 (202) 555-0101"))
        assertEquals("+12025550101", phoneKey("001 202 555 0101"))
        assertEquals("+40721234567", phoneKey("+40 721 234 567"))
        val invalid = listOf("", "123", "069 12", "+373 69 12", "+3736912345678", "abc", "069 123 45x", "0", "+",
            "++37369123456", "069123456789", "+0123456789")
        for (bad in invalid)
            assertNull(phoneKey(bad), bad)
        val d = draft("2026-11-20 09:00,A,,123,sat", "2026-11-20 09:00,B,,123,sat", "2026-11-20 09:00,C,,,sat")
        assertEquals(3, d.people.size)
        assertEquals(0, d.counts.identities)
        assertTrue(d.people.all { WARN_MISSING_CONTACT in it.warnings })
    }

    @Test fun sameNameDifferentContactsStaySeparate() {
        val d = draft("2026-11-20 09:00,Ion Popa,a@example.test,069111111,sat",
            "2026-11-20 09:00,Ion Popa,b@example.test,069222222,sat")
        assertEquals(2, d.people.size)
        assertEquals(0, d.counts.merged)
    }

    @Test fun transitiveChainsMergeAndKeepEverySourceRow() {
        val rows = listOf(
            "2026-11-20 09:00,A,a@example.test,069000001,sat",
            "2026-11-20 09:01,A,b@example.test,069000001,sat",
            "2026-11-20 09:02,A,b@example.test,069000002,sat",
            "2026-11-20 09:03,A,c@example.test,069000002,sat",
            "2026-11-20 09:04,A,c@example.test,069000003,sat",
            "2026-11-20 09:05,Other,z@example.test,069999999,sat"
        )
        for (order in listOf(rows, rows.reversed(), rows.shuffled(Random(7)), rows.shuffled(Random(11)))) {
            val d = draft(*order.toTypedArray())
            assertEquals(2, d.people.size)
            val chain = d.people.first { it.sources.size == 5 }
            assertEquals(setOf("email", "telefon"), chain.matches.toSet())
            assertEquals((2..7).toSet() - d.people.first { it.sources.size == 1 }.sources.single().row,
                chain.sources.map { it.row }.toSet())
        }
        // A late row that bridges two earlier groups joins them.
        val bridge = draft("2026-11-20 09:00,A,a@example.test,,sat", "2026-11-20 09:01,A,,069000009,sat",
            "2026-11-20 09:02,A,a@example.test,069000009,sat")
        assertEquals(1, bridge.people.size)
    }

    @Test fun personIdsAreStableAcrossOrderAndIsolatedAcrossEvents() {
        val rows = listOf(
            "2026-11-20 09:00,A,a@example.test,069000001,sat",
            "2026-11-20 09:01,A,b@example.test,069000001,sat",
            "2026-11-20 09:02,B,,069000005,sun",
            "2026-11-20 09:03,C,c@example.test,,sat"
        )
        fun ids(list: List<String>, event: String) =
            draft(*list.toTypedArray(), event = event).people.associate { p ->
                p.sources.flatMap { it.keys() }.min() to p.personId
            }
        val base = ids(rows, "e1")
        assertEquals(base, ids(rows.reversed(), "e1"))
        assertEquals(base, ids(rows.shuffled(Random(3)), "e1"))
        val other = ids(rows, "e2")
        assertEquals(base.keys, other.keys)
        for (key in base.keys) assertNotEquals(base[key], other[key])
    }

    @Test fun latestNonEmptyValueWinsByTimestampInAnyFormat() {
        val rows = listOf(
            "2026-11-20 09:00,Old Name,ana@example.test,,sat 8-12",
            "21.11.2026 10:00,Mid Name,ana@example.test,,",
            "22/11/2026 11:00:30,,ana@example.test,,sun 10-12",
            "2026-11-23T08:30,New Name,ana@example.test,,"
        )
        for (order in listOf(rows, rows.reversed())) {
            val p = draft(*order.toTypedArray()).people.single()
            assertEquals("New Name", p.displayName)
            assertEquals(listOf(Window("SUN", "10:00", "12:00")), p.windows)
            assertTrue("Nume diferite." in p.warnings)
            assertTrue(p.warnings.any { it.startsWith("Disponibilitate modificată") })
        }
    }

    @Test fun invalidTimestampsLoseToValidOnesAndAreFlagged() {
        val p = draft("2026-13-45 99:99,Broken,ana@example.test,,sat 8-12",
            "2026-11-20 09:00,Valid,ana@example.test,,sat 10-12",
            "yesterday,Words,ana@example.test,,").people.single()
        assertEquals("Valid", p.displayName)
        assertTrue("Dată nevalidă." in p.warnings)
    }

    @Test fun identicalTimestampsPreferTheLaterRowAndFlagTheConflict() {
        val p = draft("2026-11-20 09:00,First,ana@example.test,,sat 8-12",
            "2026-11-20 09:00,Second,ana@example.test,,sun 8-12").people.single()
        assertEquals("Second", p.displayName)
        assertTrue("Nume diferite." in p.warnings)
        assertTrue(p.warnings.any { it.startsWith("Disponibilitate modificată") })
    }

    @Test fun conflictingAvailabilityNeverUnionsOldAndNewWindows() {
        val p = draft("2026-11-20 09:00,A,ana@example.test,,sat 8-12", "2026-11-21 09:00,A,ana@example.test,,sun 8-12")
            .people.single()
        assertEquals(listOf(Window("SUN", "08:00", "12:00")), p.windows)
    }

    @Test fun equivalentWordingIsNotAConflict() {
        val p = draft("2026-11-20 09:00,A,ana@example.test,,Saturday morning",
            "2026-11-21 09:00,A,ana@example.test,,sâmbătă 8-12").people.single()
        assertTrue(p.warnings.none { it.startsWith("Disponibilitate") })
    }

    @Test fun blankNewerAvailabilityDoesNotEraseAnOlderOne() {
        val p = draft("2026-11-20 09:00,A,ana@example.test,,sat 8-12", "2026-11-21 09:00,A,ana@example.test,,")
            .people.single()
        assertEquals(listOf(Window("SAT", "08:00", "12:00")), p.windows)
    }
}
