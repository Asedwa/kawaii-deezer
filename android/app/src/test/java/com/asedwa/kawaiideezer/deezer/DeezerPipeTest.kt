package com.asedwa.kawaiideezer.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class DeezerPipeTest {
    private data class Call(val url: String, val cookie: String?, val bearer: String?)

    private val calls = mutableListOf<Call>()
    private var nowMs = 1_000_000_000L
    private var tokensIssued = 0
    private val ok = """{"data":{"me":{}}}"""

    private fun jwt(expiresAtMs: Long, serial: Int): String {
        val payload = """{"exp":${expiresAtMs / 1000},"n":$serial}"""
        return "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray()) + ".s"
    }

    private fun pipe(lifetimeMs: Long = 360_000L, answer: (Int) -> DeezerPipe.Reply): DeezerPipe {
        var queries = 0
        return DeezerPipe("secret-arl", { url, _, cookie, bearer ->
            calls += Call(url, cookie, bearer)
            if (url.startsWith("https://auth.deezer.com/")) {
                tokensIssued++
                DeezerPipe.Reply(200, """{"jwt":"${jwt(nowMs + lifetimeMs, tokensIssued)}","refresh_token":"r"}""")
            } else {
                answer(++queries)
            }
        }, { nowMs })
    }

    private fun failure(block: () -> Unit): String {
        try {
            block()
        } catch (e: DeezerException) {
            return e.message.orEmpty()
        }
        fail("expected DeezerException")
        return ""
    }

    @Test fun tokenIsReusedUntilShortlyBeforeItExpires() {
        val pipe = pipe { DeezerPipe.Reply(200, ok) }
        pipe.query("{}")
        nowMs += 329_000L
        pipe.query("{}")
        assertEquals(1, tokensIssued)
        nowMs += 2_000L
        pipe.query("{}")
        assertEquals(2, tokensIssued)
    }

    @Test fun cookieAndTokenEachGoToTheirOwnHostOnly() {
        pipe { DeezerPipe.Reply(200, ok) }.query("{}")
        val (auth, api) = calls
        assertTrue(auth.url.startsWith("https://auth.deezer.com/"))
        assertEquals("arl=secret-arl", auth.cookie)
        assertNull(auth.bearer)
        assertEquals("https://pipe.deezer.com/api", api.url)
        assertNull(api.cookie)
        assertTrue(api.bearer!!.startsWith("h."))
    }

    @Test fun rejectedTokenIsRenewedOnceWhetherBy401OrInsideHttp200() {
        val rejected = """{"errors":[{"message":"x","type":"JwtTokenInvalidError"}],"data":{"me":null}}"""
        for (reply in listOf(DeezerPipe.Reply(200, rejected), DeezerPipe.Reply(401, ""))) {
            tokensIssued = 0
            val pipe = pipe { n -> if (n == 1) reply else DeezerPipe.Reply(200, ok) }
            assertEquals(ok, pipe.query("{}"))
            assertEquals(2, tokensIssued)
        }
    }

    @Test fun secondRejectionFailsWithoutLeakingSecrets() {
        val pipe = pipe { DeezerPipe.Reply(401, "secret-body") }
        val message = failure { pipe.query("{}") }
        assertEquals(2, tokensIssued)
        assertFalse(message.contains("secret"))
        assertFalse(message.contains("h."))
    }

    @Test fun otherGraphQlErrorsAreLeftToTheParser() {
        val body = """{"errors":[{"type":"NotFound"}],"data":{"flowConfig":null}}"""
        assertEquals(body, pipe { DeezerPipe.Reply(200, body) }.query("{}"))
        assertEquals(1, tokensIssued)
    }

    @Test fun songTitleMentioningATokenErrorIsNotARejection() {
        val body = """{"data":{"flowConfig":{"tracks":[{"track":{"title":"JwtTokenInvalidError"}}]}}}"""
        assertEquals(body, pipe { DeezerPipe.Reply(200, body) }.query("{}"))
        assertEquals(1, tokensIssued)
    }

    @Test fun missingTokenAndServerErrorsFail() {
        val noToken = DeezerPipe("secret-arl", { _, _, _, _ -> DeezerPipe.Reply(200, "{}") }, { nowMs })
        assertFalse(failure { noToken.query("{}") }.contains("secret"))
        val refused = DeezerPipe("secret-arl", { _, _, _, _ -> DeezerPipe.Reply(403, "{}") }, { nowMs })
        assertFalse(failure { refused.query("{}") }.contains("secret"))
        failure { pipe { DeezerPipe.Reply(503, "") }.query("{}") }
    }
}
