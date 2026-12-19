package com.project.volunteer.shifts.intake

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Table-driven availability checks. Expected values are written by hand from the documented
 * conventions (morning = opening-12:00, afternoon 12:00-16:00, evening 16:00-closing, all day = shift
 * bounds) and never produced by the parser. Event hours mirror the challenge: Saturday 08:00-20:00,
 * Sunday 08:00-23:00.
 */
class AvailabilityTableTest {
    private val shifts = listOf(
        IntakeShift("T01", "SAT", "08:00", "12:00", "A", 1, 2),
        IntakeShift("T06", "SAT", "16:00", "20:00", "A", 1, 2),
        IntakeShift("T08", "SUN", "08:00", "12:00", "A", 1, 2),
        IntakeShift("T14", "SUN", "20:00", "23:00", "A", 1, 2)
    )
    private val parser = Availability(shifts)

    private val satAll = "SAT 08:00-20:00"
    private val sunAll = "SUN 08:00-23:00"
    private val none = emptyList<String>()

    private fun render(text: String) = parser.parseAvailability(text).map { "${it.day} ${it.start}-${it.end}" }

    private fun check(table: List<Pair<String, List<String>>>) {
        val failures = table.filter { (input, expected) -> render(input) != expected }
            .map { (input, expected) -> "'$input' expected $expected but was ${render(input)}" }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    // The 44 distinct non-empty expressions of the challenge file, with independently derived windows.
    private val challenge: List<Pair<String, List<String>>> = listOf(
        "14-20 duminică" to listOf("SUN 14:00-20:00"),
        "Dum. 8-12" to listOf("SUN 08:00-12:00"),
        "Sambata de la 9 pana la 13" to listOf("SAT 09:00-13:00"),
        "Sat + Sun, all day" to listOf(satAll, sunAll),
        "Saturday afternoon" to listOf("SAT 12:00-16:00"),
        "Sunday 12:00-18:00" to listOf("SUN 12:00-18:00"),
        "Sâmbătă toată ziua, duminică dimineața" to listOf(satAll, "SUN 08:00-12:00"),
        "Sâmbătă: 12-20" to listOf("SAT 12:00-20:00"),
        "ambele zile" to listOf(satAll, sunAll),
        "de la 10 la 14 sâmbătă" to listOf("SAT 10:00-14:00"),
        "depinde" to none,
        "dimineața" to none,
        "doar duminică" to listOf(sunAll),
        "doar sâmbătă" to listOf(satAll),
        "duminica dimineata" to listOf("SUN 08:00-12:00"),
        "duminică 8-16" to listOf("SUN 08:00-16:00"),
        "duminică după-amiaza" to listOf("SUN 12:00-16:00"),
        "duminică seara" to listOf("SUN 16:00-23:00"),
        "duminică toată ziua" to listOf(sunAll),
        "duminică între 12 și 20" to listOf("SUN 12:00-20:00"),
        "după 16:00 ambele zile" to listOf("SAT 16:00-20:00", "SUN 16:00-23:00"),
        "după ora 14" to none,
        "nu pot duminică" to listOf(satAll),
        "nu pot sâmbătă" to listOf(sunAll),
        "oricând" to listOf(satAll, sunAll),
        "sambata dimineata" to listOf("SAT 08:00-12:00"),
        "sat morning" to listOf("SAT 08:00-12:00"),
        "sâmb. 12-16" to listOf("SAT 12:00-16:00"),
        "sâmbătă 10-16" to listOf("SAT 10:00-16:00"),
        "sâmbătă 12-16" to listOf("SAT 12:00-16:00"),
        "sâmbătă 12:00 - 20:00" to listOf("SAT 12:00-20:00"),
        "sâmbătă 16-20; duminică 8-12" to listOf("SAT 16:00-20:00", "SUN 08:00-12:00"),
        "sâmbătă 8-12, duminică 8-12" to listOf("SAT 08:00-12:00", "SUN 08:00-12:00"),
        "sâmbătă 8:00–12:00, duminică 16-20" to listOf("SAT 08:00-12:00", "SUN 16:00-20:00"),
        "sâmbătă dimineața" to listOf("SAT 08:00-12:00"),
        "sâmbătă după-amiaza" to listOf("SAT 12:00-16:00"),
        "sâmbătă seara" to listOf("SAT 16:00-20:00"),
        "sâmbătă și duminică după prânz" to listOf("SAT 12:00-16:00", "SUN 12:00-16:00"),
        "toată ziua sâmbătă" to listOf(satAll),
        "vineri seara" to none,
        "weekend" to listOf(satAll, sunAll),
        "încă nu știu" to none,
        "воскресенье весь день" to listOf(sunAll),
        "суббота утро" to listOf("SAT 08:00-12:00")
    )

    @Test fun allFortyFourChallengeExpressions() {
        assertEquals(44, challenge.map { it.first }.distinct().size)
        check(challenge)
        assertEquals(39, challenge.count { it.second.isNotEmpty() })
    }

    @Test fun localChallengeFileIsFullyCoveredByTheTable() {
        val file = Path.of("../voluntari.csv")
        assumeTrue(Files.exists(file))
        val known = challenge.map { it.first }.toSet()
        val actual = parseSignups(Files.readAllBytes(file), mutableListOf())
            .map { it.availability }.filter { it.isNotBlank() }.toSet()
        assertEquals(emptySet(), actual - known, "Expressions missing from the table")
        assertEquals(emptySet(), known - actual)
    }

    @Test fun caseWhitespaceDiacriticsAndAbbreviations() = check(listOf(
        "SÂMBĂTĂ DIMINEAȚA" to listOf("SAT 08:00-12:00"),
        "Sambata Dimineata" to listOf("SAT 08:00-12:00"),
        "sâmbătă dimineaţa" to listOf("SAT 08:00-12:00"),
        "   sâmbătă \t  8   -   12   " to listOf("SAT 08:00-12:00"),
        "sâmbătă\u00a08-12" to listOf("SAT 08:00-12:00"),
        "SAT 8-12" to listOf("SAT 08:00-12:00"),
        "Sat. 8-12" to listOf("SAT 08:00-12:00"),
        "sâmb 8-12" to listOf("SAT 08:00-12:00"),
        "Sun. 8-12" to listOf("SUN 08:00-12:00"),
        "DUM 8-12" to listOf("SUN 08:00-12:00"),
        "Duminică 08:00 – 12:00" to listOf("SUN 08:00-12:00"),
        "СУББОТА УТРО" to listOf("SAT 08:00-12:00"),
        "Воскресенье 10-14" to listOf("SUN 10:00-14:00"),
        "суббота и воскресенье весь день" to listOf(satAll, sunAll),
        "sat si sun dimineata" to listOf("SAT 08:00-12:00", "SUN 08:00-12:00"),
        "Saturday and Sunday afternoon" to listOf("SAT 12:00-16:00", "SUN 12:00-16:00"),
        "both days" to listOf(satAll, sunAll),
        "weekend seara" to listOf("SAT 16:00-20:00", "SUN 16:00-23:00")
    ))

    @Test fun dashVariantsAndDecimalTimes() = check(listOf(
        "sâmbătă 8-12" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8–12" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8—12" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8−12" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8\u201012" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8\u201112" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8\u201212" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8\u201512" to listOf("SAT 08:00-12:00"),
        "sâmbătă 8.00-12.00" to listOf("SAT 08:00-12:00"),
        "sâmbătă 9.30 - 13.15" to listOf("SAT 09:30-13:15"),
        "sâmbătă de la ora 9 la ora 13" to listOf("SAT 09:00-13:00")
    ))

    @Test fun multipleDaysAndIntervals() = check(listOf(
        "sat 8-12; sat 12-16" to listOf("SAT 08:00-16:00"),
        "sat 8-10, sat 14-18" to listOf("SAT 08:00-10:00", "SAT 14:00-18:00"),
        "sat 8-14, sat 12-18" to listOf("SAT 08:00-18:00"),
        "sat 8-10 and sun 14-18" to listOf("SAT 08:00-10:00", "SUN 14:00-18:00"),
        "sâmbătă 8-10 și duminică 14-18" to listOf("SAT 08:00-10:00", "SUN 14:00-18:00"),
        "sâmbătă 10-12\nduminică 14-18" to listOf("SAT 10:00-12:00", "SUN 14:00-18:00"),
        "sâmbătă dimineața\r\nduminică seara" to listOf("SAT 08:00-12:00", "SUN 16:00-23:00"),
        "sat 10-12\n\nsun 14-18\n" to listOf("SAT 10:00-12:00", "SUN 14:00-18:00"),
        "sâmbătă, duminică 8-12" to listOf("SAT 08:00-12:00", "SUN 08:00-12:00"),
        "12-16 sâmbătă" to listOf("SAT 12:00-16:00"),
        "dimineața sâmbătă" to listOf("SAT 08:00-12:00"),
        "after 14 sat" to listOf("SAT 14:00-20:00"),
        "duminică după 10" to listOf("SUN 10:00-23:00")
    ))

    @Test fun invalidTimesAreRejected() = check(listOf(
        "sat 19-10" to none, "sat 12-12" to none, "sat 09:70-10:00" to none, "sat 25-26" to none,
        "sat 8-24" to none, "sat 8-12:60" to none, "sat -" to none, "sat 8-" to none, "sat 8-12-16" to none,
        "sat 8-12, sun 19-10" to none, "sâmbătă 14.70-16" to none
    ))

    @Test fun missingDaysAreNeverInferred() = check(listOf(
        "" to none, "   " to none, "dimineața" to none, "8-12" to none, "după ora 14" to none,
        "seara" to none, "toată ziua" to none, "vineri" to none, "vineri și luni" to none,
        "sat 8-12, 14-18" to none, "sat 9-12, depinde" to none, "luni 8-12, sat 8-12" to none,
        "sâmbătă dimineața și vineri" to none
    ))

    @Test fun aloneCannotDoOneDayMeansTheOtherDayAllDay() {
        check(listOf(
            "nu pot sâmbătă" to listOf(sunAll), "Nu pot duminică." to listOf(satAll), "not Saturday" to listOf(sunAll),
            "can't sunday" to listOf(satAll), "не могу в субботу" to listOf(sunAll)
        ))
        assertTrue(parser.inferredFromNegation("nu pot sâmbătă"))
        assertTrue(!parser.inferredFromNegation("sâmbătă dimineața"))
    }

    @Test fun hoursThatFitNoWholeShiftAreDetected() {
        assertTrue(parser.fitsNoWholeShift(parser.parseAvailability("Sambata de la 9 pana la 13")))
        assertTrue(!parser.fitsNoWholeShift(parser.parseAvailability("sâmbătă 8-12")))
        assertTrue(!parser.fitsNoWholeShift(emptyList()))
    }

    @Test fun negativeAndAmbiguousExpressionsFailClosed() = check(listOf(
        "can't do sunday" to none, "except sunday" to none, "fără duminică" to none,
        "nu pot sâmbătă, duminică toată ziua" to none, "duminică toată ziua, nu pot sâmbătă" to none,
        "nu pot sâmbătă dar pot duminică" to none, "nu pot sâmbătă 8-12" to none,
        "sat or sun" to none, "sat/sun" to none, "sat sau sun" to none,
        "maybe saturday" to none, "poate sâmbătă" to none, "sâmbătă dacă pot" to none,
        "sat morning or evening" to none, "încă nu știu, sâmbătă poate" to none,
        "sat 8-12 maybe" to none, "depinde" to none, "oricând, dar nu duminică" to none
    ))

    @Test fun explicitTimesAreExactAndNotWidenedToDayParts() {
        assertEquals(listOf("SAT 10:00-16:00"), render("sâmbătă 10-16"))
        assertTrue(render("sâmbătă 10-16").none { it.contains("08:00") })
        assertEquals(listOf("SUN 12:00-18:00"), render("sunday 12-18"))
    }

    @Test fun dayPartsFollowActualShiftBounds() {
        val late = Availability(listOf(
            IntakeShift("A", "SAT", "10:00", "18:00", "P", 1, 2),
            IntakeShift("B", "SUN", "13:00", "22:00", "P", 1, 2)
        ))
        fun r(t: String) = late.parseAvailability(t).map { "${it.day} ${it.start}-${it.end}" }
        assertEquals(listOf("SAT 10:00-12:00"), r("sat morning"))
        assertEquals(listOf("SUN 13:00-16:00"), r("sun afternoon"))
        assertEquals(listOf("SAT 16:00-18:00"), r("sat evening"))
        assertEquals(listOf("SUN 16:00-22:00"), r("sun evening"))
        assertEquals(listOf("SUN 13:00-22:00"), r("sun all day"))
        assertEquals(none, r("sun morning"))
    }

    @Test fun mergeWindowsOnlyMergesWithinOneDay() {
        val merged = mergeWindows(listOf(
            Window("SAT", "08:00", "12:00"), Window("SUN", "12:00", "16:00"), Window("SAT", "12:00", "14:00")
        ))
        assertEquals(listOf(Window("SAT", "08:00", "14:00"), Window("SUN", "12:00", "16:00")), merged)
    }
}
