package com.project.volunteer.shifts.intake

import com.mongodb.client.MongoClients
import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.users.repository.UserRepository
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.mockito.Mockito
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper

class IntakeHttpTest {
    private val owner = Principal("owner", "owner@example.invalid", "Demo", "Owner",
        Jwt.withTokenValue("synthetic").header("alg","none").subject("owner").build(), emptyList())
    private val root = Path.of("../fixtures")
    private val path = "/api/v1/events/E-DEMO/shifts"

    private class Memory : IntakeStore {
        var state = IntakeSnapshot()
        override fun requireOrganizer(event: String, actor: String) {
            if (actor != "owner" || event != "E-DEMO") throw IntakeError("FORBIDDEN","Interzis",403)
        }
        override fun read(event: String) = state
        override fun save(event: String, expected: Long, next: IntakeSnapshot) {
            if (state.revision != expected) conflict()
            state = next
        }
    }

    @Test fun multipartThenJson() {
        val store = MemoryIntakeStore(Memory())
        val mvc = MockMvcBuilders.standaloneSetup(IntakeController(ImportService(store))).build()
        fun upload(base: String) = multipart("$base/preview")
            .file(MockMultipartFile("volunteers", Files.readAllBytes(root.resolve("signup.csv"))))
            .file(MockMultipartFile("shifts", Files.readAllBytes(root.resolve("intake/demo.csv"))))
        assertEquals(401, mvc.perform(upload(path)).andReturn().response.status)
        val denied = mvc.perform(upload(path.replace("E-DEMO", "other")).principal(owner)).andReturn().response
        assertEquals(403, denied.status)
        assertFalse(denied.contentAsString.contains("example.invalid"))
        val response = mvc.perform(upload(path).principal(owner)).andReturn().response
        assertEquals(200, response.status)
        assertEquals("no-store", response.getHeader("Cache-Control"))
        val mapper = JsonMapper.builder().build()
        val id = mapper.readTree(response.contentAsByteArray)["previewId"].asString()
        val body = mapper.writeValueAsBytes(CommitRequest(id,0))
        fun send() = mvc.perform(post("$path/import").principal(owner)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().response
        val result = send()
        assertEquals(200, result.status)
        assertEquals(3, mapper.readTree(result.contentAsByteArray)["imported"].asInt())
        val stale = send()
        assertEquals(409, stale.status)
        assertEquals(1, mapper.readTree(stale.contentAsByteArray)["revision"].asInt())
    }

    @Test fun excelWindows1250UploadIsAcceptedOverHttp() {
        val mvc = MockMvcBuilders.standaloneSetup(IntakeController(ImportService(MemoryIntakeStore(Memory())))).build()
        val ansi = charset("windows-1250")
        val volunteers = "name;email;phone;age;availability\nŞtefan Ţăran;stefan@example.invalid;;30;sâmbătă 9-12\n"
            .toByteArray(ansi)
        val shifts = "ID,Zi,Început,Sfârșit,Post,Minim,Maxim\nS1,Sâmbătă,09:00,12:00,Înregistrare,1,1\n"
            .toByteArray(Charsets.UTF_8)
        val response = mvc.perform(multipart("$path/preview")
            .file(MockMultipartFile("volunteers", volunteers)).file(MockMultipartFile("shifts", shifts))
            .principal(owner)).andReturn().response
        assertEquals(200, response.status)
        assertEquals(1, JsonMapper.builder().build().readTree(response.contentAsByteArray)["counts"]["rows"].asInt())
    }

    @Test fun missingOrInactiveMembershipCannotReadContacts() {
        val users = Mockito.mock(UserRepository::class.java)
        val events = Mockito.mock(EventRepository::class.java)
        val store = MongoIntakeStore(Mockito.mock(MongoTemplate::class.java), events, users)
        val user = Mockito.mock(com.project.volunteer.users.User::class.java)
        Mockito.`when`(users.findById("u")).thenReturn(java.util.Optional.of(user))
        for (role in com.project.volunteer.users.UserRole.entries) {
            Mockito.`when`(user.role).thenReturn(role)
            Mockito.`when`(user.status).thenReturn(com.project.volunteer.users.UserStatus.ACTIVE)
            assertEquals(403, assertFailsWith<IntakeError> { store.requireOrganizer("other", "u") }.status)
        }
        Mockito.`when`(user.role).thenReturn(com.project.volunteer.users.UserRole.NGO)
        val owned = Mockito.mock(com.project.volunteer.event.Event::class.java)
        Mockito.`when`(events.findByIdAndCreatedBy("e", "u")).thenReturn(java.util.Optional.of(owned))
        store.requireOrganizer("e","u")
        Mockito.`when`(user.status).thenReturn(com.project.volunteer.users.UserStatus.SUSPENDED)
        assertEquals(403, assertFailsWith<IntakeError> { store.requireOrganizer("e","u") }.status)
    }

    @Test fun isolatedMongoRoundTrip() {
        val uri = (System.getProperty("ion.test.uri") ?: System.getenv("ION_TEST_URI")).orEmpty()
        assumeTrue(uri.startsWith("mongodb://127.0.0.1:"))
        MongoClients.create(uri).use { client ->
            val mongo = MongoTemplate(client, "ion_disposable")
            val store = MongoIntakeStore(mongo, Mockito.mock(EventRepository::class.java),
                Mockito.mock(UserRepository::class.java))
            val event = UUID.randomUUID().toString()
            val d = prepare(Files.readAllBytes(root.resolve("signup.csv")),
                Files.readAllBytes(root.resolve("intake/demo.csv")))
            val state = IntakeSnapshot(1, d.shifts, d.people, d.people.takeLast(2).map { it.personId })
            store.save(event,0,state)
            assertEquals(state,store.read(event))
            assertFailsWith<IntakeError> { store.save(event,0,state) }
            store.save(event,1,state.copy(revision = 2))
            val docs = mongo.getCollection("shiftEvents")
            val match = org.bson.Document("_id", event)
            docs.updateOne(match, org.bson.Document("\$set",org.bson.Document("assignments",listOf("A-1"))))
            assertFailsWith<IntakeError> { store.save(event,2,state.copy(revision = 3)) }
            assertEquals(2L,store.read(event).revision)
            docs.deleteOne(match)

            val volunteers = Path.of("../voluntari.csv")
            val shifts = Path.of("../ture.csv")
            if (Files.exists(volunteers) && Files.exists(shifts)) {
                val isolated = object : IntakeStore by store {
                    override fun requireOrganizer(event: String, actor: String) = Unit
                }
                val service = ImportService(isolated)
                fun preview() = service.preview(event, "owner",
                    Files.readAllBytes(volunteers), Files.readAllBytes(shifts))
                val upload = preview()
                val first = service.commit(event, "owner", CommitRequest(upload.previewId, 0))
                val saved = store.read(event)
                assertEquals(120, saved.people().size)
                assertEquals(14, saved.shifts.size)
                val excluded = saved.people().filter { it.windows.isEmpty() }.flatMap { it.sourceRows }.sorted()
                assertEquals(120, first.imported + first.skipped)
                assertEquals(first.skipped, saved.people().count { it.windows.isEmpty() })
                assertEquals(excluded.distinct(), excluded)
                val again = preview()
                val retry = service.commit(event, "owner", CommitRequest(again.previewId, 1))
                assertEquals(0, retry.added)
                assertEquals(1L, retry.revision)
                docs.deleteOne(match)
            }
        }
    }
}
