package com.project.volunteer.event

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventVisibilityTest {
    private val anonymous = EventViewer(null, false)
    private val volunteer = EventViewer("vol", false)
    private val owner = EventViewer("ngo", false)
    private val moderator = EventViewer("mod", true)

    @Test fun everyoneSeesPublishedEvents() {
        for (viewer in listOf(anonymous, volunteer, owner, moderator)) {
            assertTrue(viewer.canSee("PUBLISHED", "ngo"))
            assertTrue(viewer.canSee("COMPLETED", "ngo"))
        }
    }

    @Test fun draftsPendingAndRejectedStayWithOwnerAndModerators() {
        for (status in listOf("DRAFT", "PENDING_APPROVAL", "REJECTED")) {
            assertFalse(anonymous.canSee(status, "ngo"))
            assertFalse(volunteer.canSee(status, "ngo"))
            assertFalse(EventViewer("other-ngo", false).canSee(status, "ngo"))
            assertTrue(owner.canSee(status, "ngo"))
            assertTrue(moderator.canSee(status, "ngo"))
        }
    }

    @Test fun publicStatusesNeverIncludeHiddenOnes() {
        assertEquals(
            setOf("DRAFT", "PENDING_APPROVAL", "REJECTED"),
            EventStatusApi.entries.map { it.name }.toSet() - EventViewer.PUBLIC_STATUSES
        )
    }
}
