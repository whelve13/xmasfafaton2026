package com.project.volunteer.shifts.intake

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.text.Normalizer

class IntakeError(val code: String, override val message: String, val status: Int = 400, val revision: Long? = null) :
    RuntimeException(message)

internal fun invalid(message: String): Nothing = throw IntakeError("INVALID_INPUT", message)

internal fun fold(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").lowercase().trim().replace(Regex("[\\s\\u00a0]+"), " ")

data class Issue(val file: String, val row: Int, val message: String)
internal data class CsvRow(val line: Int, val fields: Map<String, String>) {
    operator fun get(key: String) = fields[key].orEmpty()
}

private val headers = mapOf(
    "marca temporala" to "timestamp", "nume complet" to "name", "full name" to "name",
    "telefon" to "phone", "varsta" to "age", "disponibilitate" to "availability",
    "post preferat" to "preferred post", "marime tricou" to "shirt", "observatii" to "notes",
    "zi" to "day", "inceput" to "start", "sfarsit" to "end", "minim" to "min",
    "maxim" to "max", "shift id" to "id", "minimum" to "min", "maximum" to "max"
)

internal const val MAX_BYTES = 1_048_576
internal const val CONFLICT = 409
private const val MAX_ROWS = 2500
private const val MAX_COLUMNS = 64
private const val MAX_FIELD = 4096

private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

// Bytes where Windows-1250 (Romanian, Central Europe) differs from Windows-1252: ă Ă ș/ş Ș/Ş ț/ţ Ț/Ţ.
private val ROMANIAN_ANSI = setOf(0xE3, 0xC3, 0xBA, 0xAA, 0xFE, 0xDE)
private const val FIRST_LETTER = 0xC0
private const val MIN_CYRILLIC_LETTERS = 3

private fun startsWith(bytes: ByteArray, prefix: ByteArray) =
    bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }

// Excel writes "CSV (Comma delimited)" in the system ANSI page, "CSV UTF-8" with a BOM and "Unicode Text" as UTF-16.
private fun charsetFor(bytes: ByteArray): Charset {
    val high = bytes.map { it.toInt() and 0xFF }
    fun letter(i: Int) = i in high.indices && high[i] >= FIRST_LETTER
    val inRuns = high.indices.count { letter(it) && (letter(it - 1) || letter(it + 1)) }
    val letters = high.count { it >= FIRST_LETTER }
    return when {
        letters >= MIN_CYRILLIC_LETTERS && inRuns * 2 >= letters -> charset("windows-1251")
        high.any { it in ROMANIAN_ANSI } -> charset("windows-1250")
        else -> charset("windows-1252")
    }
}

private fun decode(bytes: ByteArray, file: String): String {
    if (bytes.size > MAX_BYTES) invalid("Fișierul $file depășește 1 MB.")
    val utf16 = bytes.size >= 2 && (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ||
        bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
    val text = try {
        when {
            utf16 -> strict(StandardCharsets.UTF_16, bytes)
            startsWith(bytes, UTF8_BOM) || isUtf8(bytes) -> bytes.decodeToString(throwOnInvalidSequence = true)
            else -> strict(charsetFor(bytes), bytes)
        }
    } catch (_: CharacterCodingException) {
        invalid("Salvați fișierul $file în format CSV UTF-8.")
    }
    if (text.contains('\u0000')) invalid("Salvați fișierul $file în format CSV UTF-8.")
    return text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n') + "\n"
}

private fun strict(charset: Charset, bytes: ByteArray) = charset.newDecoder()
    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
    .decode(ByteBuffer.wrap(bytes)).toString()

private fun isUtf8(bytes: ByteArray) = try {
    bytes.decodeToString(throwOnInvalidSequence = true)
    true
} catch (_: CharacterCodingException) {
    false
}

internal fun readCsv(bytes: ByteArray, file: String, issues: MutableList<Issue>): List<CsvRow> =
    CsvReader(decode(bytes, file), file, issues).read()

// Keep physical lines for diagnostics, including quoted multiline fields.
private class CsvReader(
    private val input: String, private val file: String, private val issues: MutableList<Issue>
) {
    private val header = input.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    private val separator = listOf(';', '\t').fold(',') { best, c ->
        if (header.count { it == c } > header.count { it == best }) c else best
    }
    private val rows = mutableListOf<CsvRow>()
    private var columns = emptyList<String>()
    private val cells = mutableListOf<String>()
    private val value = StringBuilder()
    private var line = 1
    private var first = 1
    private var quoted = false
    private var closed = false
    private var bad = false
    private var i = 0

    fun read(): List<CsvRow> {
        while (i < input.length) {
            val ch = input[i++]
            consume(ch)
            if (ch == '\n') line++
            if (value.length > MAX_FIELD) bad = true
        }
        if (quoted) issues += Issue(file, first, "Ghilimele neînchise. Verificați restul fișierului.")
        if (columns.isEmpty()) invalid("Fișierul $file nu are antet.")
        return rows
    }

    private fun consume(ch: Char) {
        when {
            quoted -> consumeQuoted(ch)
            ch == separator || ch == '\n' -> finishField(ch == '\n')
            closed -> if (!ch.isWhitespace()) bad = true
            ch == '"' && value.isBlank() -> { value.clear(); quoted = true }
            ch == '"' -> bad = true
            else -> value.append(ch)
        }
    }

    private fun consumeQuoted(ch: Char) {
        when {
            ch != '"' -> value.append(ch)
            input.getOrNull(i) == '"' -> { value.append('"'); i++ }
            else -> { quoted = false; closed = true }
        }
    }

    private fun finishField(end: Boolean) {
        if (cells.size >= MAX_COLUMNS) invalid("Prea multe coloane în $file, rândul $first.")
        cells += value.toString().trim()
        value.clear()
        closed = false
        if (end) {
            finishRow()
            cells.clear()
            bad = false
            first = line + 1
        }
    }

    private fun readHeader() {
        columns = cells.map { fold(it) }.map { headers[it] ?: it }
        val required = if (file == "volunteers") listOf("name", "availability")
            else listOf("id", "day", "start", "end", "post", "min", "max")
        val missing = required.filterNot(columns::contains).toMutableList()
        if (file == "volunteers" && "email" !in columns && "phone" !in columns) missing += "Email / Telefon"
        if (bad || columns.distinct().size != columns.size)
            invalid("Corectați antetul CSV din $file. Verificați coloanele duplicate.")
        if (missing.isNotEmpty()) invalid("Adăugați în $file coloanele lipsă: " + missing.joinToString())
    }

    private fun finishRow() {
        if (!bad && cells.all { it.isEmpty() }) return
        if (columns.isEmpty()) {
            readHeader()
        } else if (bad || cells.size > columns.size) {
            issues += Issue(file, first, "Verificați ghilimelele și numărul de coloane.")
        } else {
            if (cells.size < columns.size) issues += Issue(file, first, "Câmpurile lipsă sunt tratate ca goale.")
            rows += CsvRow(first, columns.zip(cells).toMap())
        }
        if (rows.size > MAX_ROWS || issues.size > MAX_ROWS) invalid("Împărțiți $file în fișiere mai mici.")
    }
}
