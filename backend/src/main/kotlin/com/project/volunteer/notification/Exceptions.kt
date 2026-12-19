package com.project.volunteer.notification

import com.project.volunteer.BusinessException
import com.project.volunteer.ErrorCode
import org.springframework.http.HttpStatus

class EmailNotFoundException
    (
    message: String = "Email address not found",
    status: HttpStatus = HttpStatus.NOT_FOUND
) : BusinessException(
    message = message,
    status = status,
    errorCode = ErrorCode.E404_004.value
)

class EmailPlaceholderException
    (
    message: String = "Replace me",
    status: HttpStatus = HttpStatus.NOT_FOUND
) : BusinessException(
    message = message,
    status = status,
    errorCode = ErrorCode.E404_004.value
)
