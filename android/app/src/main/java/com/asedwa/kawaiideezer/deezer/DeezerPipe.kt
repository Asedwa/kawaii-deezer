package com.asedwa.kawaiideezer.deezer

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import org.json.JSONObject

/**
 * Posts GraphQL bodies to `pipe.deezer.com`. The session cookie is exchanged for a token that
 * lives a few minutes; the token stays in this object's memory and never reaches a log or a
 * message. Building the queries and reading the answers is Rust's job.
 */
internal class DeezerPipe(
    private val arl: String,
    private val transport: Transport = HttpTransport,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    internal data class Reply(val code: Int, val body: String)
    internal fun interface Transport {
        fun post(url: String, body: String, cookie: String?, bearer: String?): Reply
    }

    private class Token(val value: String, val expiresAtMs: Long)

    private val tokenLock = Any()
    private var token: Token? = null

    fun query(body: String): String {
        val first = currentToken()
        val reply = transport.post(API_URL, body, null, first.value)
        if (!isTokenRejected(reply)) return successBody(reply)
        val retry = transport.post(API_URL, body, null, currentToken(rejected = first).value)
        if (isTokenRejected(retry)) throw DeezerException("Deezer oturumu doğrulanamadı")
        return successBody(retry)
    }

    private fun currentToken(rejected: Token? = null): Token = synchronized(tokenLock) {
        token?.takeIf { it !== rejected && nowMs() < it.expiresAtMs - EXPIRY_MARGIN_MS }
            ?: requestToken().also { token = it }
    }

    private fun requestToken(): Token {
        val body = successBody(transport.post(AUTH_URL, "", "arl=$arl", null))
        val jwt = runCatching { JSONObject(body).optString("jwt") }.getOrDefault("")
        if (jwt.isBlank()) throw DeezerException("Deezer oturumu doğrulanamadı")
        // Without a readable expiry the token still works; it is just renewed for the next call.
        val expiresAtMs = runCatching {
            val payload = jwt.split('.')[1].decodeBase64()!!.utf8()
            JSONObject(payload).getLong("exp") * 1000L
        }.getOrDefault(0L)
        return Token(jwt, expiresAtMs)
    }

    /** Deezer reports a bad token as HTTP 200 with a typed error, not only as HTTP 401. */
    private fun isTokenRejected(reply: Reply): Boolean {
        if (reply.code == 401) return true
        if (reply.code != 200 || !reply.body.contains(TOKEN_ERROR_PREFIX)) return false
        val errors = runCatching { JSONObject(reply.body).optJSONArray("errors") }.getOrNull() ?: return false
        return (0 until errors.length()).any {
            errors.optJSONObject(it)?.optString("type").orEmpty().startsWith(TOKEN_ERROR_PREFIX)
        }
    }

    private fun successBody(reply: Reply): String {
        if (reply.code !in 200..299) throw DeezerException("Deezer bağlantı hatası (HTTP ${reply.code})")
        return reply.body
    }

    private object HttpTransport : Transport {
        override fun post(url: String, body: String, cookie: String?, bearer: String?): Reply {
            val request = Request.Builder()
                .url(url)
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
                .header("Accept", "application/json")
                .apply {
                    if (cookie != null) header("Cookie", cookie)
                    if (bearer != null) header("Authorization", "Bearer $bearer")
                }
                .build()
            return DeezerHttp.gatewayClient.newCall(request).execute().use { response ->
                Reply(response.code, response.body?.string().orEmpty())
            }
        }
    }

    private companion object {
        const val AUTH_URL = "https://auth.deezer.com/login/arl?jo=p&rto=c&i=c"
        const val API_URL = "https://pipe.deezer.com/api"
        const val TOKEN_ERROR_PREFIX = "JwtToken"
        const val EXPIRY_MARGIN_MS = 30_000L
    }
}
