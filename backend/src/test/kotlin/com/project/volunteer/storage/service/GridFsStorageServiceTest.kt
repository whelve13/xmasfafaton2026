package com.project.volunteer.storage.service

import com.mongodb.client.gridfs.GridFSFindIterable
import com.mongodb.client.gridfs.model.GridFSFile
import com.project.volunteer.storage.StorageNotFoundException
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.bson.BsonObjectId
import org.bson.Document
import org.bson.types.ObjectId
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.any
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.gridfs.GridFsResource
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile

class GridFsStorageServiceTest {

    private val gridFsTemplate: GridFsTemplate = mock(GridFsTemplate::class.java)
    private val service = GridFsStorageService(gridFsTemplate)

    @Test
    fun uploadStoresSanitizedFileWithMetadataAndReturnsHexId() {
        val objectId = ObjectId()
        val file = MockMultipartFile(
            "files",
            "../nested/cover.png",
            "image/png",
            "png-bytes".toByteArray()
        )
        val metadataCaptor = ArgumentCaptor.forClass(Document::class.java)
        `when`(
            gridFsTemplate.store(
                any(InputStream::class.java),
                eq("cover.png"),
                eq("image/png"),
                metadataCaptor.capture()
            )
        ).thenReturn(objectId)

        val ref = service.upload(file, "folder-123")

        assertEquals(objectId.toHexString(), ref.fileId)
        assertEquals("cover.png", ref.name)
        assertEquals("image/png", ref.contentType)
        assertEquals(file.size, ref.size)
        assertEquals("folder-123", metadataCaptor.value.getString("folderId"))
        assertEquals("image/png", metadataCaptor.value.getString("contentType"))
    }

    @Test
    fun uploadFallsBackToOctetStreamWhenContentTypeBlank() {
        val objectId = ObjectId()
        val file = MockMultipartFile("files", "data.bin", " ", byteArrayOf(1, 2, 3))
        `when`(
            gridFsTemplate.store(
                any(InputStream::class.java),
                eq("data.bin"),
                eq(MediaType.APPLICATION_OCTET_STREAM_VALUE),
                any(Document::class.java)
            )
        ).thenReturn(objectId)

        val ref = service.upload(file, "folder-1")

        assertEquals(MediaType.APPLICATION_OCTET_STREAM_VALUE, ref.contentType)
    }

    private fun stubFind(result: GridFSFile?) {
        val iterable = mock(GridFSFindIterable::class.java)
        `when`(gridFsTemplate.find(any(Query::class.java))).thenReturn(iterable)
        `when`(iterable.limit(1)).thenReturn(iterable)
        `when`(iterable.first()).thenReturn(result)
    }

    @Test
    fun loadReturnsGridFsResourceForExistingObjectId() {
        val objectId = ObjectId()
        val gridFsFile = mock(GridFSFile::class.java)
        val resource = mock(GridFsResource::class.java)
        stubFind(gridFsFile)
        `when`(gridFsTemplate.getResource(gridFsFile)).thenReturn(resource)
        `when`(gridFsFile.id).thenReturn(BsonObjectId(objectId))

        val loaded = service.load(objectId.toHexString())

        assertEquals(resource, loaded)
    }

    @Test
    fun loadThrowsStorageNotFoundForLegacyNonObjectId() {
        assertThrows(StorageNotFoundException::class.java) {
            service.load("5fab523c-a5ef-4ae4-8bfc-8683ec7913a8:4b68af82-8f1f-4910-be47-72bb79bed018")
        }
        verify(gridFsTemplate, never()).find(any(Query::class.java))
    }

    @Test
    fun loadThrowsStorageNotFoundWhenGridFsFileMissing() {
        val objectId = ObjectId()
        stubFind(null)

        assertThrows(StorageNotFoundException::class.java) {
            service.load(objectId.toHexString())
        }
    }

    @Test
    fun downloadCopiesBytesToOutputStream() {
        val objectId = ObjectId()
        val payload = "image-data".toByteArray()
        val gridFsFile = mock(GridFSFile::class.java)
        val resource = mock(GridFsResource::class.java)
        stubFind(gridFsFile)
        `when`(gridFsTemplate.getResource(gridFsFile)).thenReturn(resource)
        `when`(resource.inputStream).thenReturn(payload.inputStream())

        val out = ByteArrayOutputStream()
        service.download(objectId.toHexString(), out)

        assertArrayEquals(payload, out.toByteArray())
    }

    @Test
    fun deleteIgnoresLegacyNonObjectIdAndDeletesValidObjectId() {
        service.delete("old-drive-id")
        verify(gridFsTemplate, never()).delete(any(Query::class.java))

        val objectId = ObjectId()
        service.delete(objectId.toHexString())
        verify(gridFsTemplate).delete(any(Query::class.java))
    }

    @Test
    fun deleteFolderDeletesByFolderMetadata() {
        val queryCaptor = ArgumentCaptor.forClass(Query::class.java)

        service.deleteFolder("folder-42")

        verify(gridFsTemplate).delete(queryCaptor.capture())
        assertEquals("folder-42", queryCaptor.value.queryObject.getString("metadata.folderId"))
    }
}
