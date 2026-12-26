package com.timmnery.enso.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*

/** 계정이 동기화 서버에 들어갈 때 쓰는 것. 토큰과 동기화 키는 계정 라이브러리가 줘요. */
class SyncAuth(val kid: String, val accessToken: String, val syncKey: String, val tokenServer: String)

open class SyncException(message: String) : IOException(message)
/** 다시 로그인해야 해요. */
class SyncAuthException(message: String) : SyncException(message)
/** 서버가 바쁘거나 오류예요. */
class SyncServerException(val status: Int) : SyncException("sync server answered $status")
/** 동기화하는 동안 다른 기기가 먼저 올렸어요. */
class SyncConflictException : SyncException("server changed during sync")
class SyncCryptoException(message: String) : SyncException(message)

class HttpReply(val status: Int, headers: Map<String, String>, val body: String) {
    private val headers = headers.mapKeys { it.key.lowercase() }
    operator fun get(name: String): String? = headers[name.lowercase()]
    val ok get() = status in 200..299
}

fun interface Http {
    fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpReply
}

/** 기본 통신. */
object UrlHttp : Http {
    /** 폰에 직접 설치한 인증서도 믿기로 했을 때만 채워요. */
    @Volatile var sockets: javax.net.ssl.SSLSocketFactory? = null

    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpReply {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            if (c is javax.net.ssl.HttpsURLConnection) sockets?.let { c.sslSocketFactory = it }
            c.requestMethod = method
            c.connectTimeout = 20_000
            c.readTimeout = 45_000
            c.instanceFollowRedirects = false
            headers.forEach(c::setRequestProperty)
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = c.responseCode
            val text = (if (status >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            return HttpReply(status, c.headerFields.filterKeys { it != null }.mapValues { it.value.last() }, text)
        } finally {
            c.disconnect()
        }
    }
}

/** 파이어폭스 동기화의 암호화 묶음. AES-256-CBC로 잠그고 HMAC-SHA256으로 바뀌지 않았는지 확인해요. */
class KeyBundle(private val enc: ByteArray, private val mac: ByteArray) {
    init { if (enc.size != 32 || mac.size != 32) throw SyncCryptoException("bad key size") }

    fun encrypt(text: String): String {
        val iv = ByteArray(16).also(random::nextBytes)
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(enc, "AES"), IvParameterSpec(iv)) }
        val sealed = Base64.getEncoder().encodeToString(c.doFinal(text.toByteArray()))
        return buildJsonObject { put("ciphertext", sealed); put("IV", Base64.getEncoder().encodeToString(iv)); put("hmac", sign(sealed)) }.toString()
    }

    fun decrypt(payload: String): String = try {
        val o = Json.parseToJsonElement(payload).jsonObject
        val sealed = o.str("ciphertext") ?: throw SyncCryptoException("no ciphertext")
        if (!MessageDigest.isEqual(sign(sealed).toByteArray(), o.str("hmac").orEmpty().lowercase().toByteArray())) throw SyncCryptoException("hmac mismatch")
        val iv = Base64.getDecoder().decode(o.str("IV").orEmpty())
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(enc, "AES"), IvParameterSpec(iv)) }
        c.doFinal(Base64.getDecoder().decode(sealed)).decodeToString()
    } catch (e: SyncException) {
        throw e
    } catch (e: Exception) {
        throw SyncCryptoException("unreadable record: ${e.javaClass.simpleName}")
    }

    private fun sign(sealed: String) = hmac(mac, sealed).joinToString("") { "%02x".format(it) }

    companion object {
        private val random = SecureRandom()
        fun ofSyncKey(key: String): KeyBundle {
            val raw = Base64.getUrlDecoder().decode(key.trimEnd('='))
            if (raw.size != 64) throw SyncCryptoException("bad sync key")
            return KeyBundle(raw.copyOfRange(0, 32), raw.copyOfRange(32, 64))
        }
        fun ofPair(pair: JsonArray?): KeyBundle? = pair.strings().takeIf { it.size == 2 }?.let { (e, m) -> KeyBundle(Base64.getDecoder().decode(e), Base64.getDecoder().decode(m)) }
    }
}

private fun hmac(key: ByteArray, text: String): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(text.toByteArray())

/** 요청 하나하나에 서명하는 Hawk 방식. */
fun hawk(id: String, key: String, method: String, url: String, seconds: Long, nonce: String): String {
    val u = URI(url)
    val port = if (u.port != -1) u.port else if (u.scheme == "http") 80 else 443
    val path = u.rawPath.ifEmpty { "/" } + (u.rawQuery?.let { "?$it" } ?: "")
    val text = "hawk.1.header\n$seconds\n$nonce\n${method.uppercase()}\n$path\n${u.host.lowercase()}\n$port\n\n\n"
    val sig = Base64.getEncoder().encodeToString(hmac(key.toByteArray(), text))
    return "Hawk id=\"$id\", ts=\"$seconds\", nonce=\"$nonce\", mac=\"$sig\""
}

/** 동기화 저장소. 토큰은 끝나기 전에 스스로 새로 받아요. */
class Storage(private val http: Http, private val auth: SyncAuth, private val now: () -> Long = System::currentTimeMillis) {
    private val random = SecureRandom()
    private var clockOffset = 0L
    private var id = ""
    private var key = ""
    private var endpoint = ""
    private var expires = 0L
    var account = ""; private set
    /** 서버가 이만큼(초) 쉬었다 오라고 했어요. */
    var backoff = 0L; private set

    fun open(force: Boolean = false) {
        if (!force && now() < expires) return
        val base = auth.tokenServer.trimEnd('/')
        val url = if (base.endsWith("1.0/sync/1.5")) base else "$base/1.0/sync/1.5"
        val r = http.send("GET", url, mapOf("Accept" to "application/json", "Authorization" to "Bearer ${auth.accessToken}", "X-KeyID" to auth.kid), null)
        syncClock(r["X-Timestamp"])
        if (r.status == 401 || r.status == 403) throw SyncAuthException("token server refused: ${r.status}")
        if (!r.ok) throw SyncServerException(r.status)
        val o = Json.parseToJsonElement(r.body).jsonObject
        id = o.str("id") ?: throw SyncServerException(r.status)
        key = o.str("key") ?: throw SyncServerException(r.status)
        endpoint = o.str("api_endpoint")?.trimEnd('/') ?: throw SyncServerException(r.status)
        account = (o["uid"] as? JsonPrimitive)?.content.orEmpty()
        expires = now() + ((o["duration"] as? JsonPrimitive)?.longOrNull ?: 3600) * 800
    }

    private fun syncClock(seconds: String?) { seconds?.toDoubleOrNull()?.let { clockOffset = (it * 1000).toLong() - now() } }

    fun call(method: String, path: String, body: String? = null, since: String? = null, missingOk: Boolean = false, retried: Boolean = false): HttpReply {
        open()
        val url = "$endpoint/$path"
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(9).also(random::nextBytes))
        val headers = buildMap {
            put("Accept", "application/json")
            put("Authorization", hawk(id, key, method, url, (now() + clockOffset) / 1000, nonce))
            if (body != null) put("Content-Type", "application/json; charset=utf-8")
            if (since != null) put("X-If-Unmodified-Since", since)
        }
        val r = http.send(method, url, headers, body)
        syncClock(r["X-Weave-Timestamp"])
        r["X-Weave-Backoff"]?.toLongOrNull()?.let { backoff = maxOf(backoff, it) }
        return when {
            r.status == 401 && !retried -> { open(force = true); call(method, path, body, since, missingOk, retried = true) }
            r.status == 401 -> throw SyncAuthException("storage refused")
            r.status == 412 -> throw SyncConflictException()
            r.status == 404 && missingOk -> r
            !r.ok -> throw SyncServerException(r.status)
            else -> r
        }
    }
}

fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")
