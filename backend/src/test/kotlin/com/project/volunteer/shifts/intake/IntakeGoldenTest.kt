package com.project.volunteer.shifts.intake

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import tools.jackson.databind.json.JsonMapper

class IntakeGoldenTest {
    private val root = Path.of("../fixtures")
    private val mapper = JsonMapper.builder().build()
    private fun checkJson(name: String, data: Any) {
        val file = root.resolve("golden/$name.json")
        assertEquals(mapper.readTree(file.toFile()), mapper.readTree(mapper.writeValueAsString(data)))
    }

    @Test fun syntheticContract() {
        val signups = Files.readAllBytes(root.resolve("signup.csv"))
        val draft = prepare(signups, Files.readAllBytes(root.resolve("intake/demo.csv")))
        checkJson("people", draft.people.map { it.toPerson() })
        checkJson("shifts", draft.shifts)
        checkJson("shifts-shortage", prepare(signups, Files.readAllBytes(root.resolve("intake/shortage.csv"))).shifts)
        checkJson("preview", IntakePreview("demo-preview", 0, 0, emptyList(), draft.people, draft.shifts,
            draft.issues, draft.counts))
        val real = root.resolve("../ture.csv")
        if (Files.exists(real)) checkJson("shifts-real", prepare(signups, Files.readAllBytes(real)).shifts)
    }
}
