package com.timmnery.enso.core

import kotlin.test.*
import kotlinx.serialization.json.*

class PrefsTest {
    private val yes = JsonPrimitive(true); private val no = JsonPrimitive(false)
    private val back = Pref("zen.tabs.close-on-back-with-no-history", true, shared = true); private val page = Pref("browser.startup.page", 3, shared = true)

    @Test fun values() {
        assertEquals(true, back.of(emptyMap())); assertEquals(3, page.of(mapOf("browser.startup.page" to JsonNull)))
        val m = back.put(page.put(emptyMap(), 1), false); assertEquals(false, back.of(m)); assertEquals(1, page.of(m))
        assertEquals(emptyMap(), page.put(back.put(m, true), 3))
        assertEquals(3, page.of(mapOf("browser.startup.page" to JsonPrimitive("이상한 값"))))
    }

    @Test fun zenFirstThenBothWays() {
        val mine = mapOf("a" to yes, "b" to JsonNull, "c" to no, "d" to yes)
        val theirs = mapOf("a" to no, "b" to yes, "c" to JsonNull, "other" to yes)          // d는 젠이 맞추지 않아요
        val first = PrefPlan.of(null, mine, theirs)
        assertEquals(mapOf<String, JsonPrimitive>("a" to no, "b" to yes, "c" to JsonNull), first.take); assertTrue(first.send.isEmpty()); assertFalse("d" in first.base)
        val now = mine + first.take
        assertTrue(PrefPlan.of(first.base, now, theirs).let { it.take.isEmpty() && it.send.isEmpty() })
        // 폰에서만 바꾼 것은 보내고, PC에서만 바꾼 것은 받고, 둘 다 바꿨으면 젠을 따라요.
        val next = PrefPlan.of(first.base, now + mapOf("a" to yes, "c" to yes), theirs + mapOf("b" to JsonNull, "c" to no))
        assertEquals(mapOf<String, JsonPrimitive>("a" to yes), next.send); assertEquals(mapOf<String, JsonPrimitive>("b" to JsonNull, "c" to no), next.take)
        assertEquals(mapOf<String, JsonPrimitive>("a" to yes, "b" to JsonNull, "c" to no), next.base)
    }

    @Test fun recordName() = assertEquals("e2VjODAzMGY3LWMyMGEtNDY0Zi05YjBlLTEzYTNhOWU5NzM4NH0=", PrefsSync.ID)

    /** 서버 흉내. 올린 기록에 엔소가 모르는 설정이 그대로 남아 있어야 해요. */
    private class Server(val pair: Pair<ByteArray, ByteArray>, sync: String) : Http {
        val keys = KeyBundle(pair.first, pair.second)
        val store = HashMap<String, Pair<String, String>>(); var clock = 100
        var declined = listOf<String>(); var version = 2
        private val account = KeyBundle.ofSyncKey(sync)
        private fun wrap() = JsonArray(listOf(pair.first, pair.second).map { JsonPrimitive(java.util.Base64.getEncoder().encodeToString(it)) })
        fun tick() = "${++clock}.00"
        fun put(value: JsonObject) { store[PrefsSync.ID] = keys.encrypt(buildJsonObject { put("id", PrefsSync.ID); put("value", value) }.toString()) to tick() }
        fun value() = Json.parseToJsonElement(keys.decrypt(store[PrefsSync.ID]!!.first)).jsonObject["value"]!!.jsonObject
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpReply {
            val path = url.substringAfter("/s/", "")
            fun ok(body: String, at: String? = null) = HttpReply(200, at?.let { mapOf("X-Last-Modified" to it) }.orEmpty(), body)
            return when {
                "token" in url -> ok("""{"id":"i","key":"k","api_endpoint":"http://h/s","uid":1,"duration":3600,"hashalg":"sha256"}""")
                path == "info/collections" -> ok(buildJsonObject { put("meta", 1.0); put("crypto", 1.0); store[PrefsSync.ID]?.let { put("prefs", it.second.toDouble()) } }.toString())
                path == "storage/meta/global" && method == "GET" -> ok(buildJsonObject { put("payload", buildJsonObject { put("storageVersion", 5); put("engines", buildJsonObject { if ("prefs" !in declined) put("prefs", buildJsonObject { put("version", version); put("syncID", "x") }) }); put("declined", declined.json()) }.toString()) }.toString(), "1.00")
                path == "storage/meta/global" -> { declined = Json.parseToJsonElement(Json.parseToJsonElement(body!!).jsonObject.str("payload")!!).jsonObject.strings("declined"); ok("\"2.00\"", "2.00") }
                path == "storage/crypto/keys" -> ok(buildJsonObject { put("payload", account.encrypt(buildJsonObject { put("default", wrap()) }.toString())) }.toString(), "1.00")
                path.startsWith("storage/prefs") && method == "GET" -> ok(JsonArray(store.map { (id, v) -> buildJsonObject { put("id", id); put("payload", v.first) } }).toString(), store[PrefsSync.ID]?.second)
                path.startsWith("storage/prefs") -> {
                    if (headers["X-If-Unmodified-Since"] != store[PrefsSync.ID]?.second) return HttpReply(412, emptyMap(), "")
                    val o = Json.parseToJsonElement(body!!).jsonArray[0].jsonObject; val at = tick(); store[o.str("id")!!] = o.str("payload")!! to at; ok("""{"success":["${o.str("id")}"],"failed":{},"modified":$at}""", at)
                }
                else -> HttpReply(404, emptyMap(), "")
            }
        }
    }
    private class Phone(var values: Map<String, JsonPrimitive>) : PrefHost {
        override var prefState = PrefState()
        override fun mine() = values
        override fun matched(take: Map<String, JsonPrimitive>, state: PrefState) { values = values + take; prefState = state }
    }

    @Test fun wholeTrip() {
        val sync = Base64Key; val server = Server(ByteArray(32) { 5 } to ByteArray(32) { 9 }, sync)
        val storage = Storage(server, SyncAuth("1-abc", "t", sync, "http://h/token")); val phone = Phone(mapOf("zen.a" to yes, "zen.b" to JsonNull))
        val job = PrefsSync(phone)
        assertEquals(PrefResult.WAITING, job.run(storage, sync))
        server.put(JsonObject(mapOf("zen.a" to no, "zen.b" to yes, "browser.x" to JsonPrimitive("그대로"), "services.sync.prefs.sync.zen.a" to yes)))
        assertEquals(PrefResult.DONE, job.run(storage, sync)); assertEquals(mapOf<String, JsonPrimitive>("zen.a" to no, "zen.b" to yes), phone.values)
        phone.values = phone.values + ("zen.a" to JsonNull)
        assertEquals(PrefResult.DONE, job.run(storage, sync))
        assertEquals(JsonNull, server.value()["zen.a"]); assertEquals("그대로", server.value().str("browser.x")); assertEquals(yes, server.value()["services.sync.prefs.sync.zen.a"])
        server.put(JsonObject(server.value() + ("zen.b" to no))); job.run(storage, sync); assertEquals(no, phone.values["zen.b"])
        server.declined = listOf("prefs", "tabs"); server.put(JsonObject(server.value() + ("zen.b" to yes)))
        assertEquals(PrefResult.OFF, job.run(storage, sync)); assertEquals(no, phone.values["zen.b"])
        job.run(storage, sync, turnOn = true); assertEquals(listOf("tabs"), server.declined); assertEquals(PrefResult.DONE, job.run(storage, sync)); assertEquals(yes, phone.values["zen.b"])
    }
    private val Base64Key = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(64) { it.toByte() })
}
