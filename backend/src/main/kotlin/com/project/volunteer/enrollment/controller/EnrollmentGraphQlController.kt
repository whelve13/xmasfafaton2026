package com.project.volunteer.enrollment.controller

import com.project.volunteer.config.jwt.Principal
import com.project.volunteer.config.toLanguageApi
import com.project.volunteer.enrollment.service.EnrollmentService
import com.project.volunteer.enrollment.toCreateEnrollmentApi
import com.project.volunteer.enrollment.toEnrollmentGql
import com.project.volunteer.enrollment.toGenericPayloadGQL
import com.project.volunteer.graphql.model.ConfirmEnrollmentInputGQL
import com.project.volunteer.graphql.model.CreateEnrollmentInputGQL
import com.project.volunteer.graphql.model.EnrollmentGQL
import com.project.volunteer.graphql.model.GenericPayloadGQL
import com.project.volunteer.graphql.model.UnenrollInputGQL
import java.util.*
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller

@Controller
class EnrollmentGraphQlController(
    private val enrollmentService: EnrollmentService
) {
    @MutationMapping
    fun enroll(
        @Argument input: CreateEnrollmentInputGQL,
        locale: Locale
    ): EnrollmentGQL {
        return enrollmentService.enroll(
            request = input.toCreateEnrollmentApi(),
            language = locale.toLanguageApi()
        ).toEnrollmentGql()
    }

    @MutationMapping
    fun confirmEnrollment(
        @Argument input: ConfirmEnrollmentInputGQL
    ): GenericPayloadGQL {
        return enrollmentService.confirmEnrollment(input.enrollmentId).toGenericPayloadGQL()
    }

    @MutationMapping
    fun unenroll(
        @Argument input: UnenrollInputGQL
    ): GenericPayloadGQL {
        return enrollmentService.unenroll(input.eventId).toGenericPayloadGQL()
    }

    @QueryMapping
    fun getCurrentUserEnrollments(principal: Principal): List<EnrollmentGQL> {
        return enrollmentService.getCurrentUserEnrollments(principal.userId)
            .map { it.toEnrollmentGql() }
    }

    @QueryMapping
    fun getEventEnrollmentById(
        @Argument id: String,
        principal: Principal
    ): EnrollmentGQL? {
        return enrollmentService.getEventEnrollmentById(id, principal.userId)?.toEnrollmentGql()
    }
}
