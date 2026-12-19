package com.project.volunteer.twoFactor.service

import com.project.volunteer.twoFactor.ConfirmTwoFactorApi
import org.springframework.security.access.prepost.PreAuthorize

interface TwoFactorService {

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun initiateTwoFactorActivation(userId: String): Boolean

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun confirmTwoFactorActivation(userId: String, input: ConfirmTwoFactorApi): Boolean

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun selfInitiateTwoFactorActivation(): Boolean

    @PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR', 'NGO', 'VOLUNTEER')")
    fun selfConfirmTwoFactorActivation(input: ConfirmTwoFactorApi): Boolean
}
