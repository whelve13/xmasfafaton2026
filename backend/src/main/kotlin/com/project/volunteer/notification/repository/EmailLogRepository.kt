package com.project.volunteer.notification.repository

import com.project.volunteer.notification.EmailLog
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.stereotype.Repository

@Repository
interface EmailLogRepository : MongoRepository<EmailLog, String>
