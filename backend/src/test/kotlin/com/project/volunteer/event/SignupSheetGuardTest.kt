package com.project.volunteer.event

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.mock.web.MockMultipartFile

class SignupSheetGuardTest {
    private val signup = Files.readAllBytes(Path.of("../fixtures/signup.csv"))

    private fun workbook(vararg cells: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zip.write(cells.joinToString("", "<sst>", "</sst>") { "<si><t>$it</t></si>" }.toByteArray())
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    @Test fun signupCsvIsDetected() {
        assertTrue(looksLikeSignupSheet(signup))
        assertTrue(looksLikeSignupSheet("Nume;Email;Telefon;Disponibilitate\nA;a@x.ro;1;sat".toByteArray()))
        assertTrue(looksLikeSignupSheet("a@x.ro\nb@y.ro\nc@z.ro\n".toByteArray(Charsets.UTF_16LE).let {
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + it
        }))
    }

    @Test fun excelWorkbooksAreDetected() {
        assertTrue(looksLikeSignupSheet(workbook("Name", "Email", "Phone", "Availability", "ana@example.invalid")))
        assertFalse(looksLikeSignupSheet(workbook("Budget", "Venue", "Total")))
    }

    @Test fun ordinaryAttachmentsPass() {
        val program = "Program\n09:00 Welcome\n10:00 Workshop\nContact: info@ngo.example"
        assertFalse(looksLikeSignupSheet(program.toByteArray()))
        assertFalse(looksLikeSignupSheet(ByteArray(2000) { (it % 7).toByte() }))
        assertFalse(looksLikeSignupSheet(ByteArray(0)))
        assertFalse(looksLikeSignupSheet(byteArrayOf(0x50, 0x4B, 1, 2, 3)))
    }

    @Test fun uploadsOfSignupSheetsAreRefusedButImagesAndPdfsSkipTheCheck() {
        val sheet = MockMultipartFile("file", "volunteers.csv", "text/csv", signup)
        val error = assertFailsWith<SignupSheetException> { rejectSignupSheets(listOf(sheet)) }
        assertEquals("SIGNUP_SHEET_DETECTED", error.errorCode)
        assertEquals(422, error.status.value())
        rejectSignupSheets(listOf(MockMultipartFile("file", "poster.png", "image/png", signup)))
        rejectSignupSheets(listOf(MockMultipartFile("file", "rules.pdf", "application/pdf", ByteArray(10))))
        val rules = MockMultipartFile("file", "rules.txt", "text/plain", "Rules of the day".toByteArray())
        rejectSignupSheets(listOf(rules))
    }
}
