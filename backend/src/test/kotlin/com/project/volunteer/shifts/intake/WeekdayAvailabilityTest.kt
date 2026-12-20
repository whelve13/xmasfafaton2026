package com.project.volunteer.shifts.intake

import com.project.volunteer.shifts.contracts.Window
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WeekdayAvailabilityTest {
    @Test
    fun `dayCode supports all seven days in RO EN and RU`() {
        assertEquals("MON", dayCode("MON"))
        assertEquals("MON", dayCode("Luni"))
        assertEquals("MON", dayCode("Понедельник"))
        assertEquals("TUE", dayCode("marți"))
        assertEquals("WED", dayCode("WED"))
        assertEquals("WED", dayCode("Miercuri"))
        assertEquals("WED", dayCode("Среда"))
        assertEquals("THU", dayCode("Joi"))
        assertEquals("FRI", dayCode("FRI"))
        assertEquals("FRI", dayCode("Vineri"))
        assertEquals("FRI", dayCode("Пятница"))
        assertEquals("SAT", dayCode("Sâmbătă"))
        assertEquals("SUN", dayCode("Duminică"))
    }

    @Test
    fun `parseAvailability parses weekday windows alongside weekend windows`() {
        val shifts = listOf(
            IntakeShift("S1", "MON", "09:00", "12:00", "Info", 1, 2),
            IntakeShift("S2", "WED", "14:00", "18:00", "Stage", 1, 2),
            IntakeShift("S3", "SAT", "09:00", "12:00", "Gate", 1, 2)
        )
        val availability = Availability(shifts)

        assertEquals(
            listOf(Window("MON", "09:00", "12:00"), Window("WED", "14:00", "18:00")),
            availability.parseAvailability("Luni 09:00-12:00, Среда 14:00-18:00")
        )
        assertEquals(
            listOf(Window("SAT", "09:00", "12:00")),
            availability.parseAvailability("Saturday 09:00-12:00")
        )
    }
}
