package com.project.volunteer.notification.controller

import com.project.volunteer.notification.service.EmailAssetService
import java.util.concurrent.TimeUnit
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping(EmailAssetService.PUBLIC_ASSET_BASE_PATH)
class EmailAssetController(
    private val emailAssetService: EmailAssetService
) {

    @GetMapping("/${EmailAssetService.APP_LOGO_FILENAME}", produces = [MediaType.IMAGE_PNG_VALUE])
    fun getLogo(): ResponseEntity<ByteArray> =
        emailAssetService.logoBytes()?.let { pngBytes ->
            pngResponse(pngBytes)
        } ?: ResponseEntity.notFound().build()

    @GetMapping("/${EmailAssetService.QR_CODE_FILENAME}", produces = [MediaType.IMAGE_PNG_VALUE])
    fun getQrCode(@RequestParam("token") token: String): ResponseEntity<ByteArray> =
        emailAssetService.resolveQrBytesByToken(token)?.let { pngBytes ->
            pngResponse(pngBytes)
        } ?: ResponseEntity.notFound().build()

    private fun pngResponse(bytes: ByteArray): ResponseEntity<ByteArray> =
        ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(CACHE_MAX_AGE_HOURS, TimeUnit.HOURS).cachePublic())
            .contentType(MediaType.IMAGE_PNG)
            .contentLength(bytes.size.toLong())
            .body(bytes)

    private companion object {
        const val CACHE_MAX_AGE_HOURS = 24L
    }
}
