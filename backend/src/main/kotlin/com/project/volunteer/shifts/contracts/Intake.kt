package com.project.volunteer.shifts.contracts

data class Window(val day: String, val start: String, val end: String)

data class Shift(
    val shiftId: String, val day: String, val start: String, val end: String,
    val post: String, val min: Int, val max: Int
)

data class ReviewFlag(val code: String, val message: String, val field: String? = null)

// Organizer-only. Project to SafePerson before a roster leaves the organizer boundary.
data class Person(
    val personId: String, val displayName: String, val preferredPost: String? = null,
    val windows: List<Window>, val email: String? = null, val phone: String? = null,
    val age: Int? = null, val notes: String? = null, val sourceRows: List<Int> = emptyList(),
    val review: List<ReviewFlag> = emptyList(), val shirtSize: String? = null
)

data class SafePerson(val personId: String, val label: String)
