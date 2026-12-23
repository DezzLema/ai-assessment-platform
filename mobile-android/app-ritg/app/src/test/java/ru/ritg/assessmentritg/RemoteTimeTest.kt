package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.ritg.assessmentritg.data.repository.RemoteTime

class RemoteTimeTest {

    @Test
    fun `parses server ISO timestamps without fractions`() {
        assertEquals(1_779_976_000_000L, RemoteTime.toMillis("2026-05-28T13:46:40Z"))
    }

    @Test
    fun `parses ISO timestamps with milliseconds`() {
        assertEquals(1_779_976_000_123L, RemoteTime.toMillis("2026-05-28T13:46:40.123Z"))
    }

    @Test
    fun `returns null for empty and invalid values`() {
        assertNull(RemoteTime.toMillis(null))
        assertNull(RemoteTime.toMillis(""))
        assertNull(RemoteTime.toMillis("not-a-date"))
    }

    @Test
    fun `formats UTC without timezone offset`() {
        assertEquals("2026-05-28T13:46:40Z", RemoteTime.toIso(1_779_976_000_000L))
    }
}
