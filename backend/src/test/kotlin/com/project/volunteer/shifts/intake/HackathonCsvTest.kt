package com.project.volunteer.shifts.intake

import com.project.volunteer.shifts.contracts.Window
import com.project.volunteer.shifts.planner.Generator
import com.project.volunteer.shifts.planner.availableFor
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The 150 sign-ups and 14 shifts handed out for the hackathon: messy dates, phones, names and wording.
 * The sign-up sheet holds personal data, so it is not committed: put it at
 * `fixtures/intake/hackathon-volunteers.csv` to run these tests, otherwise they are skipped.
 */
class HackathonCsvTest {
    private val root = Path.of("../fixtures/intake")
    private val signups = root.resolve("hackathon-volunteers.csv")
    private val draft by lazy {
        prepare(Files.readAllBytes(signups), Files.readAllBytes(root.resolve("hackathon-shifts.csv")))
    }

    @BeforeTest fun needsTheSignupSheet() {
        assumeTrue(Files.exists(signups), "fixtures/intake/hackathon-volunteers.csv is not present")
    }

    private fun person(row: Int) = draft.people.first { p -> p.sources.any { it.row == row } }
    private fun win(row: Int) = person(row).windows.joinToString { "${it.day} ${it.start}-${it.end}" }

    @Test fun everyRowIsReadAndNothingIsRejected() {
        assertEquals(150, draft.counts.rows)
        assertEquals(14, draft.shifts.size)
        assertEquals(emptyList(), draft.parseIssues)
        assertEquals(draft.counts.rows - draft.people.size, draft.counts.merged)
    }

    @Test fun monthFirstTimestampsAreUnderstood() {
        assertEquals(java.time.LocalDateTime.of(2026, 11, 20, 9, 11), timestamp("11/20/2026 9:11"))
        assertEquals(java.time.LocalDateTime.of(2026, 11, 20, 9, 11), timestamp("20/11/2026 09:11"))
        // 05/11 fits both orders: day first unless the sheet proves month first.
        assertEquals(java.time.LocalDateTime.of(2026, 11, 5, 9, 0), timestamp("05/11/2026 9:00"))
        assertEquals(java.time.LocalDateTime.of(2026, 5, 11, 9, 0), timestamp("05/11/2026 9:00", true))
        assertNull(timestamp("32/13/2026 9:00"))
        assertTrue(draft.people.none { p -> p.warnings.any { it.startsWith("Dată nevalidă") } })
    }

    @Test fun theNewestAnswerWinsEvenWhenRowsAreOutOfOrder() {
        val header = "Marca temporală,Nume complet,Email,Telefon,Vârsta,Disponibilitate\n"
        val csv = header +
            "11/22/2026 9:00,Ana Test,ana@example.invalid,,20,duminică 8-12\n" +
            "11/21/2026 9:00,Ana Test,ana@example.invalid,,20,sâmbătă 8-12\n"
        val shifts = Files.readAllBytes(root.resolve("hackathon-shifts.csv"))
        val ana = prepare(csv.toByteArray(), shifts).people.single()
        assertEquals(listOf(Window("SUN", "08:00", "12:00")), ana.windows)
    }

    @Test fun samePhoneInEveryFormatIsOnePerson() {
        listOf("+373 69 502 816", "069 502 816", "37369502816", "0037369502816", "69502816", "+37369502816")
            .forEach { assertEquals("+37369502816", phoneKey(it), it) }
        assertNull(phoneKey("1234567"))
        // Tudor Popescu: 8-digit phone on the first sign-up, +373 on the "*.work" one.
        assertEquals(person(16).personId, person(112).personId)
        assertEquals(listOf(112, 16), person(16).sources.map { it.row })
        // Radu Țîbuleac and Laura Turcan are the same story.
        assertEquals(person(114).personId, person(120).personId)
        assertEquals(person(139).personId, person(142).personId)
    }

    @Test fun duplicatesByEmailCaseAndSpacesMerge() {
        assertEquals(person(58).personId, person(41).personId) // surrounding spaces
        assertEquals(person(62).personId, person(21).personId) // UPPERCASE
        assertEquals(person(81).personId, person(60).personId) // *.work, same phone
        assertEquals(person(151).personId, person(125).personId) // exact repeat
        assertNotNull(draft.people.firstOrNull { it.email == "mihaela.bejan@gmail.com" })
    }

    @Test fun differentPeopleWithTheSameNameStayApart() {
        assertTrue(person(63).personId != person(137).personId) // Ștefan Stratan, 31 vs 19
        assertTrue(person(73).personId != person(84).personId) // Victoria Cojocaru, 40 vs 28
    }

    @Test fun mergedNamesUseTheBestCasedSpelling() {
        assertEquals("Victoria Bivol", person(140).displayName)
        assertEquals("Mihaela Bejan", person(62).displayName)
        assertEquals("Florin Tofan", person(105).displayName)
        assertEquals("Ștefan Stratan", displayName(listOf("ȘTEFAN STRATAN")))
        assertEquals("Ana-Maria Pop", displayName(listOf("ana-maria pop")))
        assertEquals("McDonald", displayName(listOf("MCDONALD", "McDonald")))
    }

    @Test fun phrasesMapToTheRightHours() {
        assertEquals("SAT 08:00-20:00, SUN 08:00-23:00", win(4)) // ambele zile
        assertEquals("SAT 08:00-20:00, SUN 08:00-23:00", win(51)) // weekend
        assertEquals("SAT 08:00-20:00, SUN 08:00-23:00", win(59)) // oricând
        assertEquals("SAT 16:00-20:00, SUN 16:00-23:00", win(137)) // după 16:00 ambele zile
        assertEquals("SUN 14:00-20:00", win(35)) // 14-20 duminică
        assertEquals("SUN 08:00-12:00", win(46)) // Dum. 8-12
        assertEquals("SAT 12:00-16:00", win(143)) // sâmb. 12-16
        assertEquals("SAT 09:00-13:00", win(29)) // Sambata de la 9 pana la 13
        assertEquals("SAT 10:00-14:00", win(106)) // de la 10 la 14 sâmbătă
        assertEquals("SAT 16:00-20:00, SUN 08:00-12:00", win(73)) // sâmbătă 16-20; duminică 8-12
        assertEquals("SAT 08:00-12:00, SUN 16:00-20:00", win(90)) // en dash
        assertEquals("SAT 08:00-20:00, SUN 08:00-23:00", win(24)) // Sat + Sun, all day
        assertEquals("SAT 12:00-16:00", win(31)) // Saturday afternoon
        assertEquals("SAT 08:00-12:00", win(39)) // sat morning
        assertEquals("SUN 12:00-18:00", win(32)) // Sunday 12:00-18:00
        assertEquals("SUN 08:00-23:00", win(56)) // воскресенье весь день
        assertEquals("SAT 12:00-16:00, SUN 12:00-16:00", win(9)) // sâmbătă și duminică după prânz
        assertEquals("SAT 08:00-20:00, SUN 08:00-12:00", win(63)) // sâmbătă toată ziua, duminică dimineața
    }

    @Test fun russianMorningIsReadAndLaterRowWins() {
        val avail = Availability(draft.shifts)
        assertEquals(listOf(Window("SAT", "08:00", "12:00")), avail.parseAvailability("суббота утро"))
    }

    @Test fun answersWithoutADayStayFlaggedForReview() {
        listOf(2, 28, 91, 27, 48, 66, 37, 108, 74, 92, 121, 144).forEach { row ->
            assertEquals("", win(row), "row $row")
            assertTrue(person(row).toPerson().review.any { it.code == "UNKNOWN_AVAILABILITY" }, "row $row")
        }
    }

    @Test fun cannotDoOneDayMeansTheOtherDayWithANoteForTheOrganizer() {
        mapOf(23 to "SUN 08:00-23:00", 110 to "SUN 08:00-23:00", 147 to "SUN 08:00-23:00",
            150 to "SAT 08:00-20:00", 100 to "SAT 08:00-20:00").forEach { (row, hours) ->
            assertEquals(hours, win(row), "row $row")
            assertTrue(WARN_INFERRED_DAY in person(row).warnings, "row $row")
            assertTrue(person(row).toPerson().review.any { it.code == "INFERRED_DAY" }, "row $row")
        }
    }

    @Test fun importStatsOfTheMentorSheet() {
        assertEquals(120, draft.people.size)
        assertEquals(5, draft.people.count { WARN_INFERRED_DAY in it.warnings })
        assertEquals(3, draft.people.count { WARN_NO_WHOLE_SHIFT in it.warnings })
        assertEquals(6, draft.people.count { WARN_MINOR in it.warnings })
        assertEquals(16, draft.people.count { it.windows.isEmpty() })
        assertEquals(43, draft.counts.review)
    }

    @Test fun missingContactIsAllowedWhenTheOtherOneExists() {
        assertEquals("", person(11).phone)
        assertEquals("nicoleta.bivol@gmail.com", person(11).email)
        assertEquals("", person(45).email)
        assertEquals("+37379797404", person(45).phone)
        assertTrue(person(45).toPerson().review.isEmpty())
    }

    @Test fun planCoversEveryMinimumWithoutDoubleBooking() {
        val people = draft.people.map { it.toPerson() }
        val byId = people.associateBy { it.personId }
        val shifts = draft.shifts.associateBy { it.shiftId }
        for (fill in listOf(false, true)) {
            val plan = Generator(draft.shifts, people, emptyList()).run(fill)
            draft.shifts.forEach { s ->
                val seated = plan.count { it.shiftId == s.shiftId }
                assertTrue(seated >= s.min, "${s.shiftId} has $seated of ${s.min}")
                assertTrue(seated <= s.max, "${s.shiftId} has $seated over ${s.max}")
            }
            plan.groupBy { it.personId }.forEach { (id, seats) ->
                val held = seats.map { shifts.getValue(it.shiftId) }
                held.forEach { assertTrue(byId.getValue(id).availableFor(it), "$id not free for ${it.shiftId}") }
                held.forEachIndexed { i, a -> held.drop(i + 1).forEach { b ->
                    assertTrue(a.day != b.day || a.end <= b.start || b.end <= a.start, "$id double-booked") } }
            }
            assertTrue(plan.none { byId.getValue(it.personId).windows.isEmpty() })
        }
    }

    @Test fun planGivesPeopleTheirPreferredPostWhereTheSlotAllowsIt() {
        val people = draft.people.map { it.toPerson() }
        val shifts = draft.shifts.associateBy { it.shiftId }
        val plan = Generator(draft.shifts, people, emptyList()).run(true)
        val byId = people.associateBy { it.personId }
        val asked = plan.filter { byId.getValue(it.personId).preferredPost != null }
        val got = asked.count {
            fold(byId.getValue(it.personId).preferredPost.orEmpty()) == fold(shifts.getValue(it.shiftId).post)
        }
        assertTrue(got * 100 >= asked.size * 50, "only $got of ${asked.size} got their post")
    }
}
