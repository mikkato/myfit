package ru.myfit.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PKCE против RFC 7636 B.2 (вектор из SYNC-DESIGN §9): фиксированный verifier
 * даёт известный challenge; verifier 43–128 unreserved-символов; state уникален.
 */
class PkceTest {

    @Test
    fun `challenge фиксированного verifier совпадает с вектором RFC 7636 B2`() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.codeChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun `verifier длина 43-128 и только unreserved-символы`() {
        repeat(20) {
            val verifier = Pkce.newCodeVerifier()
            assertTrue(verifier.length in 43..128)
            assertTrue(
                "только [A-Za-z0-9\\-._~]: $verifier",
                verifier.all { it.isLetterOrDigit() || it in "-._~" },
            )
        }
    }

    @Test
    fun `challenge — base64url без паддинга`() {
        val challenge = Pkce.codeChallenge(Pkce.newCodeVerifier())
        assertEquals(43, challenge.length) // SHA-256 (32 Б) в base64url без «=»
        assertTrue(challenge.none { it in "+/=" })
    }

    @Test
    fun `state — hex, длиннее нуля, короче 1024, уникален на вызов`() {
        val states = List(100) { Pkce.newState() }
        assertTrue(states.all { it.length == 32 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } })
        assertEquals(100, states.distinct().size)
        assertNotEquals(states.first(), states.last())
    }
}
