package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.local.AssessmentStatus
import ru.ritg.assessmentritg.data.repository.AttemptAccess
import ru.ritg.assessmentritg.data.repository.AttemptAccess.Decision
import ru.ritg.assessmentritg.data.repository.AttemptAccess.DenyReason
import ru.ritg.assessmentritg.data.repository.AttemptAccess.Window

class AttemptAccessTest {

    private val now = 1_000_000L

    @Test
    fun `published test inside window is allowed`() {
        val decision = AttemptAccess.check(
            status = AssessmentStatus.PUBLISHED,
            now = now,
            usedAttempts = 0,
            window = Window(availableFrom = now - 1_000, availableUntil = now + 1_000, maxAttempts = 3)
        )

        assertTrue(decision is Decision.Allowed)
    }

    @Test
    fun `draft test is not available`() {
        val decision = AttemptAccess.check(
            status = AssessmentStatus.DRAFT,
            now = now,
            usedAttempts = 0,
            window = Window(null, null, null)
        )

        assertEquals(Decision.Denied(DenyReason.NOT_PUBLISHED), decision)
    }

    @Test
    fun `test before availableFrom is not started yet`() {
        val decision = AttemptAccess.check(
            status = AssessmentStatus.PUBLISHED,
            now = now,
            usedAttempts = 0,
            window = Window(availableFrom = now + 60_000, availableUntil = null, maxAttempts = null)
        )

        assertEquals(Decision.Denied(DenyReason.NOT_STARTED_YET), decision)
    }

    @Test
    fun `test after availableUntil is closed`() {
        val decision = AttemptAccess.check(
            status = AssessmentStatus.PUBLISHED,
            now = now,
            usedAttempts = 0,
            window = Window(availableFrom = null, availableUntil = now - 1, maxAttempts = null)
        )

        assertEquals(Decision.Denied(DenyReason.DEADLINE_PASSED), decision)
    }

    @Test
    fun `attempt limit is enforced`() {
        val denied = AttemptAccess.check(
            status = AssessmentStatus.PUBLISHED,
            now = now,
            usedAttempts = 2,
            window = Window(null, null, maxAttempts = 2)
        )
        val allowed = AttemptAccess.check(
            status = AssessmentStatus.PUBLISHED,
            now = now,
            usedAttempts = 1,
            window = Window(null, null, maxAttempts = 2)
        )

        assertEquals(Decision.Denied(DenyReason.NO_ATTEMPTS_LEFT), denied)
        assertTrue(allowed is Decision.Allowed)
    }

    @Test
    fun `expires at is capped by the test deadline`() {
        val start = 1_000_000L
        val duration = 30
        val deadline = start + 10 * 60_000L

        assertEquals(
            start + 30 * 60_000L,
            AttemptAccess.expiresAt(start, duration, availableUntil = null)
        )
        assertEquals(
            deadline,
            AttemptAccess.expiresAt(start, duration, availableUntil = deadline)
        )
        assertEquals(
            start + 30 * 60_000L,
            AttemptAccess.expiresAt(start, duration, availableUntil = start + 60 * 60_000L)
        )
    }
}
