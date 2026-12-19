package com.project.volunteer.twoFactor.repository

import com.project.volunteer.twoFactor.TwoFactor
import java.util.Optional
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.stereotype.Repository

@Repository
interface TwoFactorRepository : MongoRepository<TwoFactor, String> {
    fun findByUserId(userId: String): Optional<TwoFactor>
    fun deleteAllByUserId(userId: String)
}
