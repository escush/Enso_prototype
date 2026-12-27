package com.timmnery.enso.core

import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.*

/** 계정이 무엇을 맞추는지 적힌 기록(meta/global). 모든 기기가 이것을 보고 켜고 꺼요. */
class Meta(val payload: JsonObject, val stamp: String?) {
    private val engines = payload.obj("engines") ?: JsonObject(emptyMap())
    val declined = payload.strings("declined").toSet()
    fun version(engine: String): Int = (engines.obj(engine)?.get("version") as? JsonPrimitive)?.intOrNull ?: 0
    fun syncId(engine: String): String? = engines.obj(engine)?.str("syncID")

    companion object {
        fun read(storage: Storage): Meta? {
            val reply = storage.call("GET", "storage/meta/global", missingOk = true)
            if (!reply.ok) return null
            val payload = Json.parseToJsonElement(reply.body).jsonObject.str("payload")?.let { Json.parseToJsonElement(it).jsonObject } ?: return null
            if ((payload["storageVersion"] as? JsonPrimitive)?.intOrNull != 5) return null
            return Meta(payload, reply["X-Last-Modified"])
        }

        /** 이 종류의 동기화를 계정에서 켜요. PC 젠에서도 함께 켜져요. 새로 정한 id를 돌려줘요. */
        fun turnOn(storage: Storage, meta: Meta, engine: String, version: Int): String {
            val fresh = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(9).also(SecureRandom()::nextBytes))
            val next = JsonObject(meta.payload + mapOf(
                "engines" to JsonObject(meta.engines + (engine to buildJsonObject { put("version", version); put("syncID", fresh) })),
                "declined" to (meta.declined - engine).json(),
            ))
            storage.call("PUT", "storage/meta/global", buildJsonObject { put("id", "global"); put("payload", next.toString()) }.toString(), since = meta.stamp)
            return fresh
        }
    }
}

/** [collection]을 여는 열쇠와, 열쇠가 바뀐 시각. */
fun Storage.keys(collection: String, syncKey: String): Pair<KeyBundle, String?>? {
    val reply = call("GET", "storage/crypto/keys", missingOk = true)
    if (!reply.ok) return null
    val o = Json.parseToJsonElement(KeyBundle.ofSyncKey(syncKey).decrypt(Json.parseToJsonElement(reply.body).jsonObject.str("payload") ?: return null)).jsonObject
    val keys = KeyBundle.ofPair(o.obj("collections")?.get(collection) as? JsonArray) ?: KeyBundle.ofPair(o["default"] as? JsonArray) ?: return null
    return keys to reply["X-Last-Modified"]
}
