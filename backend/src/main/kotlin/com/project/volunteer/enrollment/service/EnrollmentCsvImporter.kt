package com.project.volunteer.enrollment.service

import com.project.volunteer.shifts.intake.Issue
import com.project.volunteer.shifts.intake.emailKey
import com.project.volunteer.shifts.intake.fold
import com.project.volunteer.shifts.intake.phoneKey
import com.project.volunteer.shifts.intake.readCsv

internal data class DeduplicatedCsvVolunteer(
    val firstRow: Int,
    val name: String,
    val email: String?,
    val phone: String?,
    val mergedCount: Int
)

internal data class ParsedEnrollmentCsv(
    val totalRows: Int,
    val duplicatesMerged: Int,
    val volunteers: List<DeduplicatedCsvVolunteer>,
    val warnings: List<String>
)

private data class RawVolunteerRow(
    val line: Int,
    val name: String,
    val email: String?,
    val phone: String?
) {
    fun keys(): List<String> = listOfNotNull(email, phone)
}

/**
 * Reuses the existing shifts/intake CSV reader (UTF-8 BOM, UTF-16, Windows-1250/1251/1252,
 * quoted fields, delimiter detection, and header normalization) and performs transitive
 * union-find deduplication by normalized email or phone without leaking raw PII in warnings.
 */
internal fun parseAndDeduplicateEnrollmentCsv(csvBytes: ByteArray): ParsedEnrollmentCsv {
    val issues = mutableListOf<Issue>()
    val rawRows = readCsv(csvBytes, "volunteers", issues)
    val warnings = issues.map { "Row ${it.row}: ${it.message}" }.toMutableList()

    if (rawRows.isEmpty()) {
        return ParsedEnrollmentCsv(
            totalRows = 0,
            duplicatesMerged = 0,
            volunteers = emptyList(),
            warnings = warnings
        )
    }

    val rows = rawRows.map { row ->
        RawVolunteerRow(
            line = row.line,
            name = row["name"].trim(),
            email = emailKey(row["email"]),
            phone = phoneKey(row["phone"])
        )
    }

    val groups = unionByContactKeys(rows)
    val volunteers = groups.map { group ->
        val ordered = group.sortedBy { it.line }
        val resolvedName = ordered.firstNotNullOfOrNull { it.name.takeIf(String::isNotBlank) }.orEmpty()
        val resolvedEmail = ordered.firstNotNullOfOrNull { it.email }
        val resolvedPhone = ordered.firstNotNullOfOrNull { it.phone }

        if (ordered.map { fold(it.name) }.filter(String::isNotBlank).distinct().size > 1) {
            warnings += "Row ${ordered.first().line}: conflicting names merged into one volunteer."
        }

        DeduplicatedCsvVolunteer(
            firstRow = ordered.first().line,
            name = resolvedName,
            email = resolvedEmail,
            phone = resolvedPhone,
            mergedCount = ordered.size - 1
        )
    }

    val duplicatesMerged = volunteers.sumOf { it.mergedCount }
    return ParsedEnrollmentCsv(
        totalRows = rows.size,
        duplicatesMerged = duplicatesMerged,
        volunteers = volunteers,
        warnings = warnings
    )
}

private fun unionByContactKeys(rows: List<RawVolunteerRow>): Collection<List<RawVolunteerRow>> {
    val parent = IntArray(rows.size) { it }
    fun find(index: Int): Int {
        var current = index
        while (parent[current] != current) {
            parent[current] = parent[parent[current]]
            current = parent[current]
        }
        return current
    }

    val ownerByKey = mutableMapOf<String, Int>()
    rows.forEachIndexed { idx, row ->
        row.keys().forEach { key ->
            val previous = ownerByKey.putIfAbsent(key, idx)
            if (previous != null) {
                parent[find(idx)] = find(previous)
            }
        }
    }

    return rows.indices.groupBy({ find(it) }, rows::get).values
}
