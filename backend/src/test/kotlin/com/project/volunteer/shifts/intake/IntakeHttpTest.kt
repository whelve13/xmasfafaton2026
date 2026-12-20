package com.project.volunteer.shifts.intake

import com.mongodb.client.MongoClients
import com.project.volunteer.config.jwt.CustomJwtConverter
import com.project.volunteer.event.Event
import com.project.volunteer.event.repository.EventRepository
import com.project.volunteer.users.User
import com.project.volunteer.users.UserRole
import com.project.volunteer.users.UserStatus
import com.project.volunteer.users.repository.UserRepository
import java.nio.file.Files
import java.nio.file.Path
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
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
    private val root = Path.of("../fixtures")
    private val path = "/api/v1/events/E-DEMO/shifts"
    private val users = Mockito.mock(UserRepository::class.java)
    private val events = Mockito.mock(EventRepository::class.java)
    private val access = MongoIntakeStore(Mockito.mock(MongoTemplate::class.java), events, users)
    private val store = MemoryIntakeStore(access)
    private val mvc = MockMvcBuilders.standaloneSetup(IntakeController(ImportService(store))).build()
    private val mapper = JsonMapper.builder().build()

    private fun upload() = multipart("$path/preview")
        .file(MockMultipartFile("volunteers", Files.readAllBytes(root.resolve("signup.csv"))))
        .file(MockMultipartFile("shifts", Files.readAllBytes(root.resolve("intake/demo.csv"))))

    private fun commit(previewId: String) = post("$path/import")
        .contentType(MediaType.APPLICATION_JSON)
        .content(mapper.writeValueAsBytes(CommitRequest(previewId, 0)))

    private fun account(role: UserRole, status: UserStatus = UserStatus.ACTIVE) {
        val user = Mockito.mock(User::class.java)
        Mockito.`when`(user.role).thenReturn(role)
        Mockito.`when`(user.status).thenReturn(status)
        Mockito.`when`(users.findById("owner")).thenReturn(Optional.of(user))
    }

    private fun ownedEvent() {
        val event = Mockito.mock(Event::class.java)
        Mockito.`when`(events.findByIdAndCreatedBy("E-DEMO", "owner")).thenReturn(Optional.of(event))
    }

    private fun principal(role: UserRole) =
        CustomJwtConverter().convert(
            Jwt.withTokenValue("synthetic").header("alg", "none")
                .subject("f:provider:owner").claim("external_id", "owner").claim("role", listOf(role.name))
                .claim("email", "owner@example.invalid").claim("given_name", "Demo").claim("family_name", "Owner")
                .build()
        )

    @ParameterizedTest
    @EnumSource(UserRole::class, names = ["MODERATOR", "NGO", "ADMIN"])
    fun eventOwnerCanPreviewAndCommitWithFederatedSubject(role: UserRole) {
        account(role)
        ownedEvent()
        val actor = principal(role)
        assertEquals("owner", actor.name)
        assertTrue(actor.hasRealmRole(role.name))
        val response = mvc.perform(upload().principal(actor)).andReturn().response
        assertEquals(200, response.status)
        assertEquals("no-store", response.getHeader("Cache-Control"))
        val id = mapper.readTree(response.contentAsByteArray)["previewId"].asString()
        fun send() = mvc.perform(commit(id).principal(actor)).andReturn().response
        account(role, UserStatus.SUSPENDED)
        assertEquals(403, send().status)
        assertEquals(0L, store.read("E-DEMO").revision)
        account(role)
        val result = send()
        assertEquals(200, result.status)
        assertEquals(3, mapper.readTree(result.contentAsByteArray)["imported"].asInt())
        val stale = send()
        assertEquals(409, stale.status)
        assertEquals(1, mapper.readTree(stale.contentAsByteArray)["revision"].asInt())
    }

    @Test fun anonymousCannotPreviewOrCommit() {
        assertEquals(401, mvc.perform(upload()).andReturn().response.status)
        assertEquals(401, mvc.perform(commit("another-preview")).andReturn().response.status)
    }

    @ParameterizedTest
    @EnumSource(UserRole::class)
    fun nonOwnersCannotPreviewOrCommit(role: UserRole) {
        account(role)
        val actor = principal(role)
        val denied = mvc.perform(upload().principal(actor)).andReturn().response
        assertEquals(403, denied.status)
        assertFalse(denied.contentAsString.contains("example.invalid"))
        assertEquals(403, mvc.perform(commit("another-preview").principal(actor)).andReturn().response.status)
        assertEquals(0L, store.read("E-DEMO").revision)
    }

    @Test fun excelWindows1250UploadIsAcceptedOverHttp() {
        account(UserRole.NGO)
        ownedEvent()
        val ansi = charset("windows-1250")
        val volunteers = "name;email;phone;age;availability\nŞtefan Ţăran;stefan@example.invalid;;30;sâmbătă 9-12\n"
            .toByteArray(ansi)
        val shifts = "ID,Zi,Început,Sfârșit,Post,Minim,Maxim\nS1,Sâmbătă,09:00,12:00,Înregistrare,1,1\n"
            .toByteArray(Charsets.UTF_8)
        val response = mvc.perform(multipart("$path/preview")
            .file(MockMultipartFile("volunteers", volunteers)).file(MockMultipartFile("shifts", shifts))
            .principal(principal(UserRole.NGO))).andReturn().response
        assertEquals(200, response.status)
        assertEquals(1, mapper.readTree(response.contentAsByteArray)["counts"]["rows"].asInt())
    }

    @Test fun missingInactiveAndVolunteerAccountsCannotImportEvenWithMatchingOwnerId() {
        ownedEvent()
        fun denied() {
            assertEquals(403, assertFailsWith<IntakeError> { access.requireOrganizer("E-DEMO", "owner") }.status)
        }
        denied()
        account(UserRole.VOLUNTEER)
        denied()
        for (role in UserRole.entries) {
            account(role, UserStatus.INACTIVE)
            denied()
        }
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
