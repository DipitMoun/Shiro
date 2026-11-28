package eu.kanade.tachiyomi.data.social.matrix.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionHealthRulesTest {

    @Test
    fun `a refused token means the session is gone`() {
        assertEquals(SessionHealth.Rejected, SessionHealthRules.classify("M_UNKNOWN_TOKEN: Unknown access token"))
        assertEquals(SessionHealth.Rejected, SessionHealthRules.classify("Server returned 401 Unauthorized"))
        assertEquals(SessionHealth.Rejected, SessionHealthRules.classify("soft_logout: true"))
        assertEquals(SessionHealth.Rejected, SessionHealthRules.classify("Invalid access token passed."))
    }

    @Test
    fun `a network failure is not a dead session`() {
        assertTrue(SessionHealthRules.classify("operation timed out") is SessionHealth.Unreachable)
        assertTrue(SessionHealthRules.classify("error sending request: dns error") is SessionHealth.Unreachable)
        assertTrue(SessionHealthRules.classify("Connection refused") is SessionHealth.Unreachable)
    }

    @Test
    fun `anything else is reported as it is`() {
        val health = SessionHealthRules.classify("something odd happened")
        assertTrue(health is SessionHealth.Unknown)
        assertEquals("something odd happened", (health as SessionHealth.Unknown).detail)
        assertTrue(SessionHealthRules.classify(null) is SessionHealth.Unknown)
    }
}
