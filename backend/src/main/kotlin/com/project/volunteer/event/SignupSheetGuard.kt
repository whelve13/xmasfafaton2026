package com.project.volunteer.event

import com.project.volunteer.BusinessException
import java.io.ByteArrayInputStream
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import org.springframework.http.HttpStatus
import org.springframework.web.multipart.MultipartFile

private const val SAMPLE_BYTES = 262_144
private const val HEADER_LINES = 6
private const val MIN_HEADER_SIGNALS = 3
private const val MIN_EMAILS = 3
private const val SHARED_STRINGS = "xl/sharedStrings.xml"
private const val ZIP_FIRST: Byte = 0x50
private const val ZIP_SECOND: Byte = 0x4B
private const val BOM_FIRST: Byte = -1
private const val BOM_SECOND: Byte = -2

private val emailPattern = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
private val tagPattern = Regex("<[^>]*>")

// One regex per kind of signup column. A header row that names three of these is a signup sheet.
private val headerSignals = listOf(
    Regex("""\b(nume|prenume|name|full name)\b""", RegexOption.IGNORE_CASE),
    Regex("""\be-?mail\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(telefon|phone|mobile|mobil|tel)\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(disponibil\w*|availab\w*|ore libere|free hours)\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(v[aâ]rst[aă]|age|data na[sș]terii|birth)\b""", RegexOption.IGNORE_CASE)
)

class SignupSheetException : BusinessException(
    message = "This file looks like a volunteer signup sheet with personal data. " +
        "Do not attach it to the event. Use Import volunteers on the event card instead.",
    status = HttpStatus.UNPROCESSABLE_ENTITY,
    errorCode = "SIGNUP_SHEET_DETECTED"
)

private fun hasBom(bytes: ByteArray) = bytes.size > 1 && bytes[0] == BOM_FIRST && bytes[1] == BOM_SECOND

private fun looksTextual(bytes: ByteArray): String? {
    val head = bytes.copyOf(minOf(bytes.size, SAMPLE_BYTES))
    val strict: CharsetDecoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
    return when {
        hasBom(head) -> String(head, Charsets.UTF_16LE)
        head.any { it.toInt() == 0 } -> null
        else -> runCatching { strict.decode(java.nio.ByteBuffer.wrap(head)).toString() }
            .getOrElse { String(head, Charsets.ISO_8859_1) }
    }
}

private fun workbookText(bytes: ByteArray): String? = runCatching {
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        generateSequence { zip.nextEntry }.firstOrNull { it.name == SHARED_STRINGS }?.let {
            val xml = zip.readNBytes(SAMPLE_BYTES).toString(Charsets.UTF_8)
            // Cells become lines so the header check works on the first row's words.
            xml.replace("</si>", "\n").replace(tagPattern, " ")
        }
    }
}.getOrNull()

private fun isZip(bytes: ByteArray) = bytes.size > 1 && bytes[0] == ZIP_FIRST && bytes[1] == ZIP_SECOND

private fun headerRow(lines: List<String>) = lines.take(HEADER_LINES)
    .any { line -> headerSignals.count { it.containsMatchIn(line) } >= MIN_HEADER_SIGNALS }

// A workbook keeps one cell per line, so count the kinds of column words across its first cells.
private fun workbookHeader(lines: List<String>): Boolean {
    val first = lines.take(HEADER_LINES * MIN_HEADER_SIGNALS)
    return headerSignals.count { signal -> first.any { signal.containsMatchIn(it) } } >= MIN_HEADER_SIGNALS
}

internal fun looksLikeSignupSheet(bytes: ByteArray): Boolean {
    val zip = isZip(bytes)
    val text = (if (zip) workbookText(bytes) else looksTextual(bytes)) ?: return false
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val emails = emailPattern.findAll(text).take(MIN_EMAILS).count()
    return headerRow(lines) || (zip && workbookHeader(lines) && emails > 0) || emails >= MIN_EMAILS
}

private fun sampleOf(file: MultipartFile): ByteArray? =
    runCatching { file.inputStream.use { it.readNBytes(SAMPLE_BYTES) } }.getOrNull()

private fun skipsCheck(file: MultipartFile): Boolean {
    val type = file.contentType.orEmpty().lowercase()
    return type.startsWith("image/") || type == "application/pdf"
}

// Event attachments can be listed publicly, so personal signup data must never be stored there.
internal fun rejectSignupSheets(files: List<MultipartFile>) {
    val found = files.filterNot(::skipsCheck).mapNotNull(::sampleOf).any(::looksLikeSignupSheet)
    if (found) throw SignupSheetException()
}
