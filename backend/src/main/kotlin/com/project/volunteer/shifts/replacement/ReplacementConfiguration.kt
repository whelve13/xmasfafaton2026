package com.project.volunteer.shifts.replacement

import com.project.volunteer.shifts.planner.PlanAccess
import com.project.volunteer.shifts.planner.PlanKit
import com.project.volunteer.shifts.planner.PlanStore
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class ReplacementConfiguration {
    @Bean
    @ConditionalOnMissingBean(ReplacementReader::class)
    fun replacementReader(planStore: PlanStore): ReplacementReader = PlanStoreReplacementReader(planStore)

    @Bean
    fun replacementService(
        kit: PlanKit,
        access: PlanAccess
    ) = ReplacementService(kit, access)
}
