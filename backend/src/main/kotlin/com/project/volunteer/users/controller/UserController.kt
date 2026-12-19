package com.project.volunteer.users.controller

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.users.ConsumeLoginTokenApi
import com.project.volunteer.users.CreateUserApi
import com.project.volunteer.users.LoginResponseApi
import com.project.volunteer.users.LoginUserApi
import com.project.volunteer.users.ResetPasswordApi
import com.project.volunteer.users.UpdatePasswordApi
import com.project.volunteer.users.UserApi
import com.project.volunteer.users.service.UserService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@Tag(name = "Users", description = "Group of endpoints for user management")
@RequestMapping("/api/v1/users")
class UserController(
    private val userService: UserService
) {
    @GetMapping
    @Operation(summary = "Get all users")
    fun getAll(): List<UserApi> {
        return userService.getAll()
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get user by Id")
    @ApiResponses(
        value = [ApiResponse(
            description = "OK",
            responseCode = "200",
            content = [Content(schema = Schema(implementation = UserApi::class))]
        )]
    )
    fun getById(@PathVariable id: String): UserApi {
        return userService.getById(id)
    }

    @GetMapping(params = ["email"])
    @Operation(summary = "Get user by email")
    @ApiResponses(
        value = [ApiResponse(
            description = "OK",
            responseCode = "200",
            content = [Content(schema = Schema(implementation = UserApi::class))]
        )]
    )
    fun getByEmail(@RequestParam email: String): UserApi {
        return userService.getByEmail(email)
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create user")
    fun create(
        @Valid
        @RequestBody input: CreateUserApi
    ): UserApi {
        return userService.create(input)
    }


    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Request password reset")
    @ApiResponses(
        value = [
            ApiResponse(description = "Reset request accepted and temporary password dispatched", responseCode = "200"),
            ApiResponse(description = "User not found", responseCode = "404")
        ]
    )
    fun requestPasswordReset(
        @Valid
        @RequestBody input: ResetPasswordApi
    ) {
        userService.requestPasswordReset(input.email)
    }

    @PostMapping("/password/update")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Update password using temporary password and clear the reset flag")
    @ApiResponses(
        value = [
            ApiResponse(
                description = "Password updated successfully",
                responseCode = "200",
                content = [Content(schema = Schema(implementation = UserApi::class))]
            ),
            ApiResponse(description = "Invalid password", responseCode = "400"),
            ApiResponse(description = "User not found", responseCode = "404")
        ]
    )
    fun updatePassword(
        @Valid
        @RequestBody input: UpdatePasswordApi
    ): UserApi {
        return userService.updatePassword(input)
    }

    @PostMapping("/login")
    @Operation(summary = "Login user normally and checks ia 2FA is enabled")
    fun login(@Valid @RequestBody input: LoginUserApi): LoginResponseApi {
        return userService.login(input)
    }

    @PostMapping("/auth/login-token/consume")
    @Operation(summary = "Consume a single-use post-registration login token")
    fun consumeLoginToken(@Valid @RequestBody input: ConsumeLoginTokenApi): UserApi {
        return userService.consumeLoginToken(input.token)
    }
}


