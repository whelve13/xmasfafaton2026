package com.project.volunteer.storage.service

import com.mongodb.client.gridfs.model.GridFSFile
import com.project.volunteer.storage.FileReference
import com.project.volunteer.storage.StorageNotFoundException
import java.io.OutputStream
import java.nio.file.Paths
import java.util.UUID
import org.bson.Document
import org.bson.types.ObjectId
import org.springframework.core.io.Resource
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile

@Service
class GridFsStorageService(
    private val gridFsTemplate: GridFsTemplate
) : StorageService {

    override fun upload(file: MultipartFile, folderId: String): FileReference {
        val fileName = sanitizeFileName(file.originalFilename ?: DEFAULT_FILE_NAME)
        val contentType = file.contentType?.takeIf { it.isNotBlank() }
            ?: MediaType.APPLICATION_OCTET_STREAM_VALUE
        val metadata = Document("folderId", folderId)
            .append("contentType", contentType)

        val objectId = file.inputStream.use { inputStream ->
            gridFsTemplate.store(inputStream, fileName, contentType, metadata)
        }

        return FileReference(
            fileId = objectId.toHexString(),
            name = fileName,
            contentType = contentType,
            size = file.size,
        )
    }

    override fun getOrCreateRootFolderId(): String = ROOT_FOLDER_ID

    override fun createFolder(name: String, parentFolderId: String): String =
        UUID.randomUUID().toString()

    override fun load(fileId: String): Resource {
        if (!ObjectId.isValid(fileId)) {
            throw StorageNotFoundException("File not found: $fileId")
        }

        val gridFsFile: GridFSFile = gridFsTemplate
            .find(Query.query(Criteria.where("_id").`is`(ObjectId(fileId))))
            .limit(1)
            .first()
            ?: throw StorageNotFoundException("File not found: $fileId")

        return gridFsTemplate.getResource(gridFsFile)
    }

    override fun download(fileId: String, outputStream: OutputStream) {
        load(fileId).inputStream.use { inputStream ->
            inputStream.copyTo(outputStream)
        }
    }

    override fun delete(fileId: String) {
        if (!ObjectId.isValid(fileId)) return
        gridFsTemplate.delete(
            Query.query(Criteria.where("_id").`is`(ObjectId(fileId)))
        )
    }

    override fun deleteFolder(folderId: String) {
        gridFsTemplate.delete(
            Query.query(Criteria.where("metadata.folderId").`is`(folderId))
        )
    }

    private fun sanitizeFileName(fileName: String): String =
        Paths.get(fileName).fileName?.toString()?.takeIf { it.isNotBlank() } ?: DEFAULT_FILE_NAME

    private companion object {
        const val ROOT_FOLDER_ID = "gridfs"
        const val DEFAULT_FILE_NAME = "file"
    }
}
