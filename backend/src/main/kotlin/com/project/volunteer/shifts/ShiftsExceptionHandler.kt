package com.project.volunteer.shifts

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.support.MissingServletRequestPartException

private fun body(status: HttpStatus, code: String, message: String) =
    ResponseEntity.status(status).body(mapOf("code" to code, "message" to message))

// Anything a client can get wrong in the shift API answers with a 4xx and the same { code, message }
// body as every other shift error, never a bare 500. Controller-level handlers still win first.
@RestControllerAdvice(basePackages = ["com.project.volunteer.shifts"])
class ShiftsExceptionHandler {
    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun tooLarge() = body(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "The file is too large.")

    @ExceptionHandler(
        MethodArgumentTypeMismatchException::class, MissingServletRequestParameterException::class,
        MissingServletRequestPartException::class, HttpMessageNotReadableException::class
    )
    fun invalid() = body(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "The request could not be read. Check the values.")

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun mediaType() = body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Send the data as documented.")
}
