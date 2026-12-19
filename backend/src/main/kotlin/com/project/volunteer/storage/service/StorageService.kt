package com.project.volunteer.storage.service

import com.project.volunteer.storage.FileReference
import java.io.OutputStream
import org.springframework.core.io.Resource
import org.springframework.web.multipart.MultipartFile

interface StorageService {
    fun upload(
        file: MultipartFile,
        folderId: String
    ): FileReference
    fun getOrCreateRootFolderId(): String
    fun createFolder(
        name: String,
        parentFolderId: String
    ): String
    fun load(fileId: String): Resource
    fun download(
        fileId: String,
        outputStream: OutputStream
    )
    fun delete(fileId: String)

    fun deleteFolder(folderId: String)
}
