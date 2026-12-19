package com.project.volunteer.users.repository

import com.project.volunteer.users.User
import com.project.volunteer.users.UserStatus
import java.util.*
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.stereotype.Repository

@Repository
interface UserRepository : MongoRepository<User, String> {
    fun findByEmailAndStatus(email: String, status: UserStatus = UserStatus.INACTIVE): Optional<User>
    fun findByEmail(email: String): Optional<User>
    fun existsByEmail(email: String): Boolean
}
