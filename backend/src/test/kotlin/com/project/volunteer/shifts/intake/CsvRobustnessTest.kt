package com.project.volunteer.shifts.intake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CsvRobustnessTest {
    private val shifts = """ID,Zi,Început,Sfârșit,Post,Minim,Maxim
        |A,Sâmbătă,08:00,20:00,Info,0,2
        |B,Duminică,08:00,23:00,Info,1,3""".trimMargin()
    private val head = "name,email,phone,age,availability"
    private fun volunteers(text: String, delimiter: String = ",") =
        prepare(text.replace(",", delimiter).toByteArray(), shifts.toByteArray())

    private fun failure(block: () -> Unit) = assertFailsWith<IntakeError>(block = block)

    @Test fun bomDelimitersAndQuoting() {
        val body = "$head\n\"Ana, \"\"A\"\"\",ana@example.test,,30,sat 8-12\nBob,bob@example.test,,31,sun 8-12"
        val variants = listOf(body, "\uFEFF$body", body.replace("\n", "\r\n"), body.replace("\n", "\r"),
            body + "\n\n\n")
        for (text in variants) {
            val d = prepare(text.toByteArray(), shifts.toByteArray())
            assertEquals(setOf("Ana, \"A\"", "Bob"), d.people.map { it.displayName }.toSet())
            assertEquals(2, d.counts.rows)
        }
        val semicolon = prepare(("name;email;phone;age;availability\nAna;ana@example.test;;30;sat 8-12\n" +
            "\"B;b\";b@example.test;;;sun 8-12").toByteArray(), shifts.toByteArray())
        assertEquals(setOf("Ana", "B;b"), semicolon.people.map { it.displayName }.toSet())
    }

    @Test fun physicalRowNumbersSurviveBlankLinesAndMultilineFields() {
        val text = "$head\n\nAna,ana@example.test,,30,\"sat 8-12\nsun 8-12\"\n\n" +
            "\"Bob\nSecond\",bob@example.test,,x,sun 8-12\nCy,c@example.test,,30"
        val d = prepare(text.toByteArray(), shifts.toByteArray())
        assertEquals(listOf(3, 6, 8), d.people.flatMap { it.sources }.map { it.row }.sorted())
        assertEquals(listOf("SAT 08:00-12:00", "SUN 08:00-12:00"),
            d.people.first { it.displayName == "Ana" }.windows.map { "${it.day} ${it.start}-${it.end}" })
        assertTrue(d.issues.any { it.row == 6 && it.message.startsWith("Vârstă invalidă") })
        assertTrue(d.issues.any { it.row == 8 && it.message.startsWith("Câmpurile lipsă") })
    }

    @Test fun missingColumnsAreTreatedAsEmptyAndExtraColumnsRejectedPerRow() {
        val d = volunteers("$head\nAna,ana@example.test\nBob,bob@example.test,,30,sat 8-12,extra,more\n" +
            "Cy,c@example.test,,30,sat 8-12")
        assertEquals(setOf("Ana", "Cy"), d.people.map { it.displayName }.toSet())
        assertTrue(d.issues.any { it.row == 2 && it.message.startsWith("Câmpurile lipsă") })
        assertTrue(d.issues.any { it.row == 3 && it.message.contains("coloane") })
    }

    @Test fun missingOrDuplicateHeadersStopWithRomanianMessages() {
        val noAvailability = failure { volunteers("name,email\nA,a@example.test") }
        assertTrue(noAvailability.message.contains("lipsă"), noAvailability.message)
        assertTrue(failure { volunteers("email,availability\nA,sat") }.message.contains("name"))
        assertTrue(failure { volunteers("name,availability\nA,sat") }.message.contains("Email / Telefon"))
        assertTrue(failure { volunteers("name,email,email,availability\nA,a@example.test,b@example.test,sat") }
            .message.contains("duplicate"))
        failure { volunteers("") }
        failure { volunteers("\n\n\n") }
        failure { volunteers(head) }
        failure { prepare("$head\nA,a@example.test,,30,sat".toByteArray(), "ID,Zi\nA,sat".toByteArray()) }
        failure { prepare("$head\nA,a@example.test,,30,sat".toByteArray(), "".toByteArray()) }
    }

    @Test fun undecodableBytesAreRejectedForBothFiles() {
        // 0x81 is undefined in Windows-1252/1250, and NUL bytes mean a binary file such as .xlsx.
        val bad = byteArrayOf(0x6e, 0x61, 0x6d, 0x65, 0x0a, 0x81.toByte(), 0x28)
        val binary = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x00, 0x00, 0x08, 0x00)
        for (file in listOf(bad, binary)) {
            assertTrue(failure { prepare(file, shifts.toByteArray()) }.message.contains("UTF-8"))
            assertTrue(failure { prepare("$head\nA,a@example.test,,30,sat".toByteArray(), file) }
                .message.contains("UTF-8"))
        }
    }

    private val roBody = "name,email,phone,age,availability\n" +
        "Ștefan Țăran,stefan@example.test,,30,sat 8-12\nÎnțeles Mărgărit,m@example.test,,31,sun 8-12"
    private val roShifts = shifts.replace("Info", "Înregistrare")

    private fun names(vararg volunteerBytes: ByteArray) =
        prepare(volunteerBytes[0], roShifts.toByteArray()).people.map { it.displayName }.toSet()

    @Test fun windows1250FromRomanianExcelIsDecoded() {
        // Windows-1250 has ş/ţ with cedilla, not the comma-below ș/ț, so Excel on a Romanian PC writes those.
        val text = roBody.replace('Ș', 'Ş').replace('ț', 'ţ').replace('Ț', 'Ţ')
        val bytes = text.toByteArray(charset("windows-1250"))
        assertTrue(bytes.any { it < 0 })
        assertEquals(setOf("Ştefan Ţăran", "Înţeles Mărgărit"), names(bytes))
    }

    @Test fun windows1252IsDecoded() {
        val text = roBody.replace("Ștefan Țăran", "José Müller").replace("Înțeles Mărgărit", "Zoë Dâmbu")
        assertEquals(setOf("José Müller", "Zoë Dâmbu"), names(text.toByteArray(charset("windows-1252"))))
    }

    @Test fun windows1251CyrillicIsDecoded() {
        val text = roBody.replace("Ștefan Țăran", "Иван Петров").replace("Înțeles Mărgărit", "Анна Сидорова")
        assertEquals(setOf("Иван Петров", "Анна Сидорова"), names(text.toByteArray(charset("windows-1251"))))
    }

    @Test fun utf16FromExcelUnicodeTextWithTabsIsDecoded() {
        val tabs = roBody.replace(",", "\t")
        for (cs in listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            val bom = if (cs == Charsets.UTF_16LE) byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            else byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            assertEquals(setOf("Ștefan Țăran", "Înțeles Mărgărit"), names(bom + tabs.toByteArray(cs)))
        }
    }

    @Test fun utf8StillWinsOverAnsiGuessing() {
        assertEquals(setOf("Ștefan Țăran", "Înțeles Mărgărit"), names(roBody.toByteArray()))
        assertEquals(setOf("Ștefan Țăran", "Înțeles Mărgărit"),
            names(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + roBody.toByteArray()))
    }

    @Test fun invalidAgesAndContactsKeepTheRecordAndAreReportedWithoutEchoing() {
        val text = """$head
            |Ana,not-an-email,069123456,abc,sat 8-12
            |Bob,bob@example.test,12ab,-5,sat 8-12
            |Cy,cy@example.test,+373 12,200,sat 8-12
            |Di,di@example.test,069111222,121,sat 8-12
            |Ed,ed@example.test,069111333,30,sat 8-12""".trimMargin()
        val d = volunteers(text)
        assertEquals(5, d.people.size)
        assertTrue(d.people.all { it.warnings.none { w -> w in BLOCKING_WARNINGS } })
        val invalid = d.issues.filter { it.message.contains("invalid") }
        assertEquals(setOf(2, 3, 4, 5), invalid.map { it.row }.toSet())
        assertEquals(listOf("", "", "", "", "30"), d.people.sortedBy { it.sources.single().row }.map { it.age })
        for (issue in d.issues) for (secret in listOf("not-an-email", "12ab", "abc"))
            assertFalse(issue.message.contains(secret))
    }

    @Test fun invalidContactsMakePeopleUnlinkedNotMerged() {
        val d = volunteers("$head\nAna,x,12,,sat 8-12\nBob,x,12,,sat 8-12")
        assertEquals(2, d.people.size)
        assertEquals(0, d.counts.identities)
    }

    @Test fun shiftRowsAreValidatedIndividually() {
        val text = shifts + "\nA,sat,9,10,P,1,1\nC,sun,10,9,P,1,1\nD,sat,8,9,P,-1,2\nE,sat,8,9,P,3,2\n" +
            "F,sat,8,9,P,x,2\n" +
            "G,fri,8,9,P,1,2\nH,sat,25:00,26:00,P,1,2\n,sat,8,9,P,1,2\nI,sat,8,9,,1,2\nJ,sat,8,9,P,1,2"
        val d = prepare("$head\nA,a@example.test,,30,sat".toByteArray(), text.toByteArray())
        assertEquals(listOf("A", "B", "J"), d.shifts.map { it.shiftId })
        val issues = d.parseIssues.filter { it.file == "shifts" }
        assertEquals((4..12).toList(), issues.map { it.row })
        assertTrue(issues.first().message.contains("duplicat"))
        assertTrue(issues.all { it.message.endsWith(".") || it.message.contains("≤") })
    }

    @Test fun allShiftsInvalidStopsWithGuidance() {
        val e = failure { prepare("$head\nA,a@example.test,,30,sat".toByteArray(),
            "ID,Zi,Început,Sfârșit,Post,Minim,Maxim\nA,fri,8,9,P,1,2".toByteArray()) }
        assertTrue(e.message.contains("ture"), e.message)
    }

    @Test fun oversizedFilesAndRowFloodsAreRejected() {
        val big = ByteArray(1_048_577) { 'a'.code.toByte() }
        failure { prepare(big, shifts.toByteArray()) }
        failure { prepare("$head\nA,a@example.test,,30,sat".toByteArray(), big) }
        val many = buildString {
            append(head).append('\n')
            repeat(2501) { append("N$it,u$it@example.test,,30,sat 8-12\n") }
        }
        assertTrue(failure { prepare(many.toByteArray(), shifts.toByteArray()) }.message.contains("mai mici"))
        val limit = buildString {
            append(head).append('\n')
            repeat(2500) { append("N$it,u$it@example.test,,30,sat 8-12\n") }
        }
        assertEquals(2500, prepare(limit.toByteArray(), shifts.toByteArray()).counts.rows)
        val wide = (1..65).joinToString(",") { "c$it" }
        failure { prepare("$wide\n1".toByteArray(), shifts.toByteArray()) }
    }

    @Test fun malformedQuotingLosesOnlyTheAffectedRows() {
        val strayQuote = volunteers("$head\nAna,a@example.test,,30,sat 8-12\nBo\"b,b@example.test,,30,sat 8-12\n" +
            "Cy,c@example.test,,30,sat 8-12")
        assertEquals(setOf("Ana", "Cy"), strayQuote.people.map { it.displayName }.toSet())
        assertTrue(strayQuote.issues.any { it.row == 3 && it.message.contains("ghilimelele") })
        val junkAfterQuote = volunteers("$head\n\"Ana\"x,a@example.test,,30,sat 8-12\nCy,c@example.test,,30,sat 8-12")
        assertEquals(listOf("Cy"), junkAfterQuote.people.map { it.displayName })
        val unclosed = volunteers("$head\nAna,a@example.test,,30,sat 8-12\n\"Bob,b@example.test,,30,sat 8-12\n" +
            "Cy,c@example.test,,30,sat 8-12")
        assertEquals(listOf("Ana"), unclosed.people.map { it.displayName })
        assertTrue(unclosed.issues.any { it.row == 3 && it.message.startsWith("Ghilimele neînchise") })
        val hugeField = volunteers("$head\nAna,a@example.test,,30,sat 8-12\n" + "B".repeat(5000) +
            ",b@example.test,,30,sat\nCy,c@example.test,,30,sat 8-12")
        assertEquals(setOf("Ana", "Cy"), hugeField.people.map { it.displayName }.toSet())
    }

    @Test fun messagesAndIssuesNeverContainSubmittedPersonalData() {
        val secret = "Zzyx Qwerty"
        val mail = "zzyx.qwerty@example.test"
        val phone = "+37369987654"
        val text = "$head\n$secret,$mail,$phone,not-age,depinde\n\"$secret,$mail,$phone\n$secret,$mail,$phone,1,2,3,4"
        val d = volunteers(text)
        val all = (d.issues + d.parseIssues).map { it.message } + d.people.flatMap { it.warnings }
        for (message in all) for (needle in listOf(secret, mail, phone, "Zzyx", "qwerty"))
            assertFalse(message.contains(needle, ignoreCase = true), message)
        val broken = listOf(byteArrayOf(0x41, 0xFF.toByte()), "$secret\n$mail,$phone".toByteArray(),
            "$secret,$secret".toByteArray())
        for (bad in broken) {
            val e = failure { prepare(bad, shifts.toByteArray()) }
            for (needle in listOf(secret, mail, phone)) assertFalse(e.message.contains(needle))
        }
    }
}
