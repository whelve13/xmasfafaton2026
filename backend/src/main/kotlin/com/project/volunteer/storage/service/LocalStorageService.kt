package com.project.volunteer.storage.service

import com.project.volunteer.storage.FileReference
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile

@Service
@Profile("local", "prod")
class LocalStorageService(
    @Value("\${storage.local.path:/data/uploads}") storagePath: String
) : StorageService {
    private val root = Files.createDirectories(Path.of(storagePath))
    private fun folder(id: String) = if (id == "root") root else root.resolve(UUID.fromString(id).toString())

    private fun path(id: String): Path {
        val (folderId, key) = id.split(':', limit = 2)
        return folder(folderId).resolve(UUID.fromString(key).toString())
    }

    override fun getOrCreateRootFolderId() = "root"

    override fun createFolder(name: String, parentFolderId: String): String {
        require(parentFolderId == "root")
        val id = UUID.randomUUID().toString()
        Files.createDirectory(folder(id))
        return id
    }

    override fun upload(file: MultipartFile, folderId: String): FileReference {
        val id = "$folderId:${UUID.randomUUID()}"
        file.inputStream.use { Files.copy(it, path(id)) }
        return FileReference(
            id,
            file.originalFilename ?: "file",
            file.contentType ?: "application/octet-stream",
            file.size,
        )
    }

    override fun download(fileId: String, outputStream: OutputStream) {
        Files.copy(path(fileId), outputStream)
    }

    override fun delete(fileId: String) {
        Files.deleteIfExists(path(fileId))
    }

    override fun deleteFolder(folderId: String) {
        require(folderId != "root")
        folder(folderId).toFile().deleteRecursively()
    }
}
