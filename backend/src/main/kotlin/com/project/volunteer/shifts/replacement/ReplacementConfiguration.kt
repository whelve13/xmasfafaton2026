package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.planner.PlanAccess
import com.project.volunteer.shifts.planner.PlanKit
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class ReplacementConfiguration {
    @Bean
    fun replacementService(
        kit: PlanKit,
        access: PlanAccess
    ) = ReplacementService(kit, access)
}
