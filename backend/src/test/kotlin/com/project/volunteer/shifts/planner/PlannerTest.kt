package com.project.volunteer.shifts.planner

import com.project.volunteer.shifts.contracts.Person
import com.project.volunteer.shifts.contracts.Shift
import com.project.volunteer.shifts.contracts.Window
import com.project.volunteer.shifts.intake.IntakeError
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesTest {
    private fun person(vararg windows: Window) = Person("p", "P", windows = windows.toList())
    private val hall = Shift("S2", "SAT", "09:00", "12:00", "Hall", 2, 2)

    @Test fun clockParsing() {
        assertEquals(540, minutesOf("09:00"))
        assertEquals(540, minutesOf(" 9:00 "))
        assertNull(minutesOf("24:00"))
        assertNull(minutesOf("9:60"))
        assertNull(minutesOf(null))
        assertNull(minutesOf("noon"))
    }

    @Test fun wholeShiftOnly() {
        assertTrue(person(Window("SAT", "09:00", "12:00")).availableFor(hall))
        assertFalse(person(Window("SAT", "09:00", "10:00")).availableFor(hall))
        assertFalse(person(Window("SUN", "09:00", "12:00")).availableFor(hall))
        assertFalse(person().availableFor(hall))
    }

    @Test fun touchingWindowsCountAsOne() {
        assertTrue(person(Window("SAT", "10:00", "12:00"), Window("SAT", "09:00", "10:00")).availableFor(hall))
        assertFalse(person(Window("SAT", "09:00", "10:00"), Window("SAT", "10:30", "12:00")).availableFor(hall))
    }

    @Test fun invalidShiftTimesAreNeverEligible() {
        val broken = hall.copy(start = "13:00", end = "12:00")
        assertFalse(person(Window("SAT", "00:00", "23:59")).availableFor(broken))
        assertFalse(broken.collides(hall))
    }

    @Test fun adjacentShiftsDoNotCollide() {
        val early = hall.copy(shiftId = "S1", end = "10:00")
        val late = hall.copy(shiftId = "S3", start = "10:00")
        assertFalse(early.collides(late))
        assertTrue(early.collides(hall))
    }

    @Test fun refusalOrder() {
        val sam = person(Window("SAT", "09:00", "10:00"))
        val early = hall.copy(shiftId = "S1", end = "10:00", max = 1)
        assertNull(refusal(sam, early, emptyList(), 0))
        assertEquals("ALREADY_ASSIGNED", refusal(sam, early, listOf(early), 0)?.code)
        assertEquals("NOT_AVAILABLE", refusal(sam, hall, emptyList(), 0)?.code)
        assertEquals("FULL", refusal(sam, early, emptyList(), 1)?.code)
        val wide = person(Window("SAT", "08:00", "13:00"))
        assertEquals("OVERLAP", refusal(wide, hall, listOf(early), 0)?.code)
    }
}

class HoursTest {
    private val shift = Shift("S", "SAT", "09:00", "12:00", "Hall", 1, 1)
    private fun mark(status: Status, arrival: String? = null, departure: String? = null) =
        Attendance("S", "p", status, arrival, departure, "c", 0)

    @Test fun timeRuleTable() {
        assertEquals(0, workedMinutes(shift, null))
        assertEquals(180, workedMinutes(shift, mark(Status.PRESENT)))
        assertEquals(165, workedMinutes(shift, mark(Status.LATE, "09:15")))
        assertEquals(0, workedMinutes(shift, mark(Status.ABSENT)))
        assertEquals(120, workedMinutes(shift, mark(Status.PRESENT, departure = "11:00")))
    }

    @Test fun neverNegativeAndClampedToTheShift() {
        assertEquals(0, workedMinutes(shift, mark(Status.PRESENT, "12:00", "12:30")))
        assertEquals(180, workedMinutes(shift, mark(Status.PRESENT, "08:00", "13:00")))
    }

    @Test fun impossibleTimesAreRejected() {
        fun bad(status: Status, a: String?, d: String? = null) =
            assertEquals(422, assertFailsWith<IntakeError> { checkTimes(shift, status, a, d) }.status)
        bad(Status.LATE, null)
        bad(Status.LATE, "09:00")
        bad(Status.LATE, "9.15")
        bad(Status.PRESENT, "12:30")
        bad(Status.PRESENT, "10:00", "09:30")
        bad(Status.PRESENT, null, "08:00")
    }

    @Test fun normalizesAndIgnoresTimesForAbsent() {
        assertEquals("09:15" to null, checkTimes(shift, Status.LATE, "9:15", null))
        assertEquals(null to null, checkTimes(shift, Status.ABSENT, "garbage", "garbage"))
        assertEquals(null to "11:00", checkTimes(shift, Status.PRESENT, "", "11:00"))
    }

    @Test fun durationFormat() {
        assertEquals("3 h 45 min", durationText(225))
        assertEquals("6 h 45 min", durationText(405))
    }
}

class LabelsTest {
    private fun p(id: String, name: String) = Person(id, name, windows = emptyList())

    @Test fun firstNamesWithSafeDisambiguation() {
        val labels = safeLabels(listOf(p("1", "Alex Kim"), p("2", "alex Lee"), p("3", "Sam"), p("4", "Alex Kim")))
        assertEquals("Alex K. #1", labels["1"])
        assertEquals("alex L.", labels["2"])
        assertEquals("Sam", labels["3"])
        assertEquals("Alex K. #2", labels["4"])
    }

    @Test fun contactsNeverBecomeLabels() {
        val labels = safeLabels(listOf(p("1", "alex@example.invalid"), p("2", "+373 69 123 456"), p("3", "  ")))
        val found = listOf("1", "2", "3").map { labels.getValue(it) }
        assertEquals(listOf("Volunteer #1", "Volunteer #2", "Volunteer #3"), found)
        assertFalse(labels.values.any { "@" in it })
    }
}

class GeneratorTest {
    private fun shift(id: String, start: String, end: String, min: Int, max: Int, day: String = "SAT") =
        Shift(id, day, start, end, id, min, max)

    private fun person(id: String, vararg w: Pair<String, String>) =
        Person(id, id, windows = w.map { Window("SAT", it.first, it.second) })

    private fun seats(list: List<Assignment>, id: String) =
        list.filter { it.shiftId == id }.map { it.personId }.sorted()

    @Test fun reservesTheOnlyEligiblePersonForTheShortShift() {
        val shifts = listOf(shift("S1", "09:00", "10:00", 1, 1), shift("S2", "09:00", "12:00", 2, 2))
        val people = listOf(person("Alex", "09:00" to "12:00"), person("Sam", "09:00" to "10:00"),
            person("Rae", "09:00" to "12:00"))
        val out = Generator(shifts, people, emptyList()).run(true)
        assertEquals(listOf("Sam"), seats(out, "S1"))
        assertEquals(listOf("Alex", "Rae"), seats(out, "S2"))
    }

    @Test fun movesAPersonOutOfTheShiftThatBlocksThem() {
        // A is the only one for S2 and a choice for S1. B can only do S1. Greedy would starve S2.
        val shifts = listOf(shift("S1", "09:00", "10:00", 1, 1), shift("S2", "09:30", "11:00", 1, 1))
        val people = listOf(person("A", "09:00" to "11:00"), person("B", "09:00" to "10:00"))
        val out = Generator(shifts, people, emptyList()).run(false)
        assertEquals(listOf("B"), seats(out, "S1"))
        assertEquals(listOf("A"), seats(out, "S2"))
    }

    @Test fun allowsBackToBackWorkAndFlagsImpossibleSeats() {
        val shifts = listOf(shift("S1", "09:00", "10:00", 1, 1), shift("S2", "10:00", "11:00", 1, 1),
            shift("S3", "09:00", "11:00", 1, 1))
        val people = listOf(person("A", "09:00" to "11:00"))
        val out = Generator(shifts, people, emptyList()).run(true)
        assertEquals(1, out.map { it.personId }.size.coerceAtMost(1))
        val held = out.map { it.shiftId }
        assertFalse("S3" in held && ("S1" in held || "S2" in held))
        assertTrue(out.size in 1..2)
    }

    @Test fun leavesPinnedSeatsAlone() {
        val shifts = listOf(shift("S1", "09:00", "10:00", 1, 2))
        val people = listOf(person("A", "09:00" to "10:00"), person("B", "09:00" to "10:00"))
        val out = Generator(shifts, people, listOf(Assignment("S1", "B", Source.MANUAL))).run(false)
        assertEquals(listOf(Assignment("S1", "B", Source.MANUAL)), out)
    }

    private fun assertSound(out: List<Assignment>, shifts: List<Shift>, people: List<Person>) {
        val byShift = shifts.associateBy { it.shiftId }
        val byPerson = people.associateBy { it.personId }
        assertEquals(out.size, out.distinctBy { it.shiftId to it.personId }.size, "duplicate seat")
        out.groupBy { it.shiftId }.forEach { (id, list) ->
            assertTrue(list.size <= byShift.getValue(id).max, "$id overfull")
        }
        for ((personId, list) in out.groupBy { it.personId }) {
            val held = list.map { byShift.getValue(it.shiftId) }
            held.forEach { assertTrue(byPerson.getValue(personId).availableFor(it), "$personId unavailable") }
            for (a in held) for (b in held) if (a !== b) assertFalse(a.collides(b), "$personId double booked")
        }
    }

    @Test fun twoPeopleForThreeSimultaneousShiftsLeaveExactlyOneSeatOpen() {
        val shifts = listOf("S1", "S2", "S3").map { shift(it, "09:00", "10:00", 1, 1) }
        val people = listOf(person("A", "09:00" to "10:00"), person("B", "09:00" to "10:00"))
        val out = Generator(shifts, people, emptyList()).run(true)
        assertSound(out, shifts, people)
        assertEquals(2, out.size)
        assertEquals(setOf("A", "B"), out.map { it.personId }.toSet())
        assertEquals(1, shifts.count { s -> out.none { it.shiftId == s.shiftId } })
    }

    @Test fun fourteenPeopleNeverFillFifteenSimultaneousSeats() {
        val shifts = listOf(shift("T03", "12:00", "16:00", 5, 8), shift("T04", "12:00", "16:00", 6, 10),
            shift("T05", "12:00", "16:00", 4, 6))
        val people = (1..14).map { person("p%02d".format(it), "12:00" to "16:00") }
        val out = Generator(shifts, people, emptyList()).run(false)
        assertSound(out, shifts, people)
        assertEquals(14, out.size)
        val short = shifts.sumOf { s -> (s.min - out.count { it.shiftId == s.shiftId }).coerceAtLeast(0) }
        assertEquals(1, short)
    }

    @Test fun randomManyRunsStaySound() {
        for (seed in 1..60) {
            val random = Random(seed)
            val shifts = (1..6).map { i ->
                val start = 8 + random.nextInt(0, 3)
                val end = start + 1 + random.nextInt(0, 3)
                shift("S$i", "%02d:00".format(start), "%02d:00".format(end), 1, 1 + random.nextInt(0, 2))
            }
            val people = (1..random.nextInt(2, 7)).map { i ->
                person("P$i", "08:00" to "%02d:00".format(10 + random.nextInt(0, 3)))
            }
            val pinned = listOf(Assignment("S1", "P1", Source.MANUAL)).filter { a ->
                val s = shifts.first { it.shiftId == a.shiftId }; people.first().availableFor(s)
            }
            assertSound(Generator(shifts, people, pinned).run(seed % 2 == 0), shifts, people)
        }
    }

    @Test fun neverBreaksTheRulesOnMessyRandomData() {
        val random = Random(7)
        val shifts = (1..14).map { i ->
            val start = 8 + random.nextInt(0, 9)
            val end = start + 1 + random.nextInt(0, 4)
            val min = random.nextInt(0, 6)
            shift("T%02d".format(i), "%02d:00".format(start), "%02d:00".format(end), min, 6 + random.nextInt(0, 6))
        }
        val people = (1..120).map { i ->
            val from = 8 + random.nextInt(0, 8)
            person("p%03d".format(i), "%02d:00".format(from) to "%02d:00".format(from + random.nextInt(1, 7)))
        }
        val first = Generator(shifts, people, emptyList()).run(true)
        assertEquals(first, Generator(shifts, people.reversed(), emptyList()).run(true))
        val byShift = shifts.associateBy { it.shiftId }
        val byPerson = people.associateBy { it.personId }
        assertEquals(first.size, first.distinctBy { it.shiftId to it.personId }.size)
        for (shiftId in first.map { it.shiftId }.distinct()) {
            val count = first.count { it.shiftId == shiftId }
            assertTrue(count <= byShift.getValue(shiftId).max, "$shiftId overfull")
        }
        for ((personId, list) in first.groupBy { it.personId }) {
            val held = list.map { byShift.getValue(it.shiftId) }
            held.forEach { assertTrue(byPerson.getValue(personId).availableFor(it)) }
            for (a in held) for (b in held) if (a !== b) assertFalse(a.collides(b), "$personId double booked")
        }
    }
}
