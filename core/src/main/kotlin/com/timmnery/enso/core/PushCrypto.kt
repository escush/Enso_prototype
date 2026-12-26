package com.timmnery.enso.core

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 웹사이트가 보낸 알림을 풀어요. 내용은 이 폰에 있는 열쇠로만 열려서, 중간의 서버는 읽지 못해요 (RFC 8291). */
object PushCrypto {
    class Keys(val secret: ByteArray, val public: ByteArray, val auth: ByteArray)

    private val curve: ECParameterSpec by lazy { AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java) }

    fun text(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun bytes(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trim().trimEnd('=').replace('+', '-').replace('/', '_'))

    private fun fixed(n: BigInteger): ByteArray { val b = n.toByteArray(); return ByteArray(32).also { out -> val k = minOf(32, b.size); b.copyInto(out, 32 - k, b.size - k) } }

    fun fresh(): Keys {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val at = (pair.public as ECPublicKey).w
        return Keys(fixed((pair.private as ECPrivateKey).s), byteArrayOf(4) + fixed(at.affineX) + fixed(at.affineY), ByteArray(16).also(SecureRandom()::nextBytes))
    }

    private fun mac(key: ByteArray, vararg parts: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); parts.forEach(::update); doFinal() }
    /** HKDF에서 한 덩이만 꺼내요. 32바이트까지면 충분해요. */
    private fun derive(salt: ByteArray, secret: ByteArray, info: ByteArray, size: Int) = mac(mac(salt, secret), info, byteArrayOf(1)).copyOf(size)
    private fun label(s: String) = "$s\u0000".toByteArray()

    private fun shared(keys: Keys, other: ByteArray): ByteArray {
        if (other.size != 65 || other[0] != 4.toByte()) throw SyncCryptoException("bad push key")
        val f = KeyFactory.getInstance("EC")
        val pub = f.generatePublic(ECPublicKeySpec(ECPoint(BigInteger(1, other.copyOfRange(1, 33)), BigInteger(1, other.copyOfRange(33, 65))), curve))
        return KeyAgreement.getInstance("ECDH").run { init(f.generatePrivate(ECPrivateKeySpec(BigInteger(1, keys.secret), curve))); doPhase(pub, true); generateSecret() }
    }

    private fun unseal(key: ByteArray, nonce: ByteArray, data: ByteArray, from: Int, to: Int) =
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); doFinal(data, from, to - from) }

    private fun step(nonce: ByteArray, n: Long) = nonce.copyOf().also { for (i in 0 until 8) it[11 - i] = (it[11 - i].toLong() xor (n ushr (8 * i))).toByte() }

    /** 지금 쓰는 방식(aes128gcm)과 예전 방식(aesgcm)을 모두 풀어요. */
    fun open(keys: Keys, data: ByteArray, encoding: String, headers: Map<String, String> = emptyMap()): ByteArray = when (encoding.lowercase()) {
        "aes128gcm" -> modern(keys, data)
        "aesgcm" -> old(keys, data, headers)
        else -> throw SyncCryptoException("unknown push encoding")
    }

    private fun modern(keys: Keys, data: ByteArray): ByteArray {
        if (data.size < 21) throw SyncCryptoException("push message is too short")
        val salt = data.copyOf(16); val size = BigInteger(1, data.copyOfRange(16, 20)).toInt(); val start = 21 + (data[20].toInt() and 255)
        if (size < 18 || start >= data.size) throw SyncCryptoException("bad push header")
        val sender = data.copyOfRange(21, start)
        val secret = derive(keys.auth, shared(keys, sender), label("WebPush: info") + keys.public + sender, 32)
        val key = derive(salt, secret, label("Content-Encoding: aes128gcm"), 16); val nonce = derive(salt, secret, label("Content-Encoding: nonce"), 12)
        var out = ByteArray(0); var at = start; var n = 0L
        while (at < data.size) {
            val end = minOf(at + size, data.size); val piece = unseal(key, step(nonce, n++), data, at, end)
            val stop = piece.indexOfLast { it != 0.toByte() }
            if (stop < 0 || piece[stop] != (if (end == data.size) 2 else 1).toByte()) throw SyncCryptoException("bad push padding")
            out += piece.copyOf(stop); at = end
        }
        return out
    }

    private fun old(keys: Keys, data: ByteArray, headers: Map<String, String>): ByteArray {
        val all = headers.mapKeys { it.key.lowercase().replace('-', '_') }
        fun pick(header: String, name: String) = all[header]?.split(',', ';')?.map { it.trim() }?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.trim('"')?.let(::bytes)
        val salt = pick("encryption", "salt") ?: throw SyncCryptoException("no push salt"); val sender = pick("crypto_key", "dh") ?: pick("encryption_key", "dh") ?: throw SyncCryptoException("no push key")
        val size = (all["encryption"]?.split(',', ';')?.map { it.trim() }?.firstOrNull { it.startsWith("rs=") }?.substringAfter('=')?.toIntOrNull() ?: 4096) + 16
        val secret = derive(keys.auth, shared(keys, sender), label("Content-Encoding: auth"), 32)
        val both = label("P-256") + byteArrayOf(0, 65) + keys.public + byteArrayOf(0, 65) + sender
        val key = derive(salt, secret, label("Content-Encoding: aesgcm") + both, 16); val nonce = derive(salt, secret, label("Content-Encoding: nonce") + both, 12)
        var out = ByteArray(0); var at = 0; var n = 0L
        while (at < data.size) {
            val end = minOf(at + size, data.size); val piece = unseal(key, step(nonce, n++), data, at, end)
            val pad = ((piece[0].toInt() and 255) shl 8) or (piece[1].toInt() and 255)
            if (pad + 2 > piece.size) throw SyncCryptoException("bad push padding")
            out += piece.copyOfRange(2 + pad, piece.size); at = end
        }
        return out
    }
}
