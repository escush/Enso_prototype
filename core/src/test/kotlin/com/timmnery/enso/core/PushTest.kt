package com.timmnery.enso.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails

class PushTest {
    private val keys = PushCrypto.Keys(
        PushCrypto.bytes("q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94"),
        PushCrypto.bytes("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"),
        PushCrypto.bytes("BTBZMqHH6r4Tts7J_aSIgg"))
    private val sealed = "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN"

    /** RFC 8291 5절에 실린 예제. */
    @Test fun `표준 문서의 예제를 풀어요`() = assertEquals("When I grow up, I want to be a watermelon", PushCrypto.open(keys, PushCrypto.bytes(sealed), "aes128gcm").decodeToString())

    @Test fun `한 글자라도 바뀌면 열리지 않아요`() { val b = PushCrypto.bytes(sealed); b[b.size - 1] = (b.last() + 1).toByte(); assertFails { PushCrypto.open(keys, b, "aes128gcm") } }

    @Test fun `새 열쇠는 크기가 맞고 매번 달라요`() {
        val a = PushCrypto.fresh(); val b = PushCrypto.fresh()
        assertEquals(listOf(32, 65, 16), listOf(a.secret.size, a.public.size, a.auth.size)); assertFails { assertContentEquals(a.secret, b.secret) }
    }
}
