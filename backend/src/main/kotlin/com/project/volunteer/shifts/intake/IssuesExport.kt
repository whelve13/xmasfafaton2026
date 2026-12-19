package com.project.volunteer.shifts.intake

private const val BOM = "\uFEFF"
private val formulaStarts = setOf('=', '+', '-', '@', '\t', '\r')

private const val ADD_CONTACT = "Adăugați un email sau un telefon valid în fișier sau în corecții."

private data class Advice(val prefix: String, val type: String, val fix: String)

// Messages are fixed Romanian texts that never carry submitted values, so the report can reuse them.
private val advice = listOf(
    Advice("Lipsește un contact valid", "CONTACT_LIPSA", ADD_CONTACT),
    Advice(WARN_MISSING_CONTACT, "CONTACT_LIPSA", ADD_CONTACT),
    Advice("Lipsește numele", "NUME_LIPSA", "Completați numele voluntarului."),
    Advice(WARN_MISSING_NAME, "NUME_LIPSA", "Completați numele voluntarului."),
    Advice("Confirmați disponibilitatea", "DISPONIBILITATE_NECLARA", "Alegeți ziua și intervalul orar în corecții."),
    Advice(WARN_MISSING_AVAILABILITY, "DISPONIBILITATE_NECLARA", "Alegeți ziua și intervalul orar în corecții."),
    Advice("Disponibilitate modificată", "DISPONIBILITATE_MODIFICATA", "Verificați dacă ultima valoare e cea corectă."),
    Advice("Nume diferite", "NUME_DIFERITE", "Alegeți numele corect în corecții."),
    Advice("Dată nevalidă", "DATA_INVALIDA", "Corectați marca temporală din fișier."),
    Advice("Post necunoscut", "POST_NECUNOSCUT", "Folosiți un post existent în fișierul cu ture."),
    Advice("Câmpurile lipsă", "COLOANE_LIPSA", "Completați câmpurile lipsă sau lăsați-le goale intenționat."),
    Advice("Verificați ghilimelele", "FORMAT_RAND", "Corectați ghilimelele și numărul de coloane din rând."),
    Advice("Ghilimele neînchise", "GHILIMELE_NEINCHISE", "Închideți ghilimelele; restul fișierului nu a fost citit."),
    Advice("Email invalid", "EMAIL_INVALID", "Corectați adresa de email."),
    Advice("Telefon invalid", "TELEFON_INVALID", "Corectați numărul de telefon."),
    Advice("Vârstă invalidă", "VARSTA_INVALIDA", "Introduceți o vârstă între 1 și 120."),
    Advice("ID de tură duplicat", "TURA_DUPLICAT", "Folosiți un ID unic pentru fiecare tură."),
    Advice("Lipsesc ID-ul sau postul", "TURA_INCOMPLETA", "Completați ID-ul și postul turei."),
    Advice("Folosiți sâmbătă sau duminică", "TURA_ZI_INVALIDA", "Scrieți sâmbătă sau duminică."),
    Advice("Corectați orele", "TURA_ORE_INVALIDE", "Folosiți ore valide HH:mm, cu sfârșitul după început."),
    Advice("Verificați 0", "TURA_CAPACITATE_INVALIDA", "Folosiți numere întregi cu 0 ≤ minim ≤ maxim."),
    Advice("Omis la import", "OMIS", "Reactivați rândul în corecții dacă trebuie importat.")
)
private val fallback = Advice("", "ALTA_PROBLEMA", "Verificați rândul indicat din fișier.")

private fun cell(value: String): String {
    val safe = if (value.isNotEmpty() && value[0] in formulaStarts) "'$value" else value
    return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
}

private val fileNames = mapOf("volunteers" to "voluntari", "shifts" to "ture")

private data class Line(val issue: Issue, val group: Boolean = false)

// Source-specific warnings point at the offending row; merged-record warnings list every row involved.
private fun notes(p: PersonReview): List<Line> = p.warnings.filter { it !in BLOCKING_WARNINGS }.flatMap { w ->
    val rows = p.sources.map { it.row }.sorted()
    when {
        w.startsWith("Dată nevalidă") ->
            p.sources.filter { it.timestamp.isNotBlank() && timestamp(it.timestamp) == null }
                .map { Line(Issue("volunteers", it.row, w)) }
        w.startsWith("Post necunoscut") -> {
            val source = p.sources.firstOrNull { it.preferredPost.isNotBlank() } ?: p.sources.first()
            listOf(Line(Issue("volunteers", source.row, w)))
        }
        else -> {
            val text = w + " Rânduri implicate: " + rows.joinToString("; ") + "."
            listOf(Line(Issue("volunteers", rows.first(), text), true))
        }
    }
}

internal fun issuesCsv(preview: IntakePreview): ByteArray {
    val all = preview.issues.map { Line(it) } + preview.people.flatMap(::notes)
    val lines = all.distinct().sortedWith(compareBy({ it.issue.file }, { it.issue.row }, { it.issue.message }))
        .map { (issue, group) ->
            val hint = advice.firstOrNull { issue.message.startsWith(it.prefix) } ?: fallback
            val type = (if (group) "GRUP_" else "") + hint.type
            listOf(fileNames[issue.file] ?: issue.file, issue.row.toString(), type, issue.message, hint.fix)
        }
    val header = listOf("Fișier", "Rând", "Tip problemă", "Explicație", "Corecție sugerată")
    val body = (listOf(header) + lines).joinToString("") { it.joinToString(",", transform = ::cell) + "\r\n" }
    return (BOM + body).toByteArray(Charsets.UTF_8)
}
