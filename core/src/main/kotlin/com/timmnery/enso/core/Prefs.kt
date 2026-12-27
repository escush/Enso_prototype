package com.timmnery.enso.core

import java.util.Base64
import kotlinx.serialization.json.*

/**
 * 젠의 설정 하나.
 *
 * @property name 젠의 about:config에 나오는 이름.
 * @property usual 젠의 기본값. 기본값과 같으면 저장하지 않아요.
 * @property shared 젠이 계정으로 맞추는 설정이면 true. 나머지는 젠도 기기마다 따로 둬요.
 */
class Pref<T : Any>(val name: String, val usual: T, val shared: Boolean = false) {
    @Suppress("UNCHECKED_CAST")
    fun of(all: Map<String, JsonPrimitive>): T {
        val v = all[name]?.takeUnless { it is JsonNull } ?: return usual
        return (when (usual) { is Boolean -> v.booleanOrNull; is Int -> v.intOrNull; else -> v.content.takeIf { v.isString } } ?: usual) as T
    }
    fun put(all: Map<String, JsonPrimitive>, value: T): Map<String, JsonPrimitive> = if (value == usual) all - name else all + (name to json(value))
    fun json(value: T): JsonPrimitive = when (value) { is Boolean -> JsonPrimitive(value); is Int -> JsonPrimitive(value); else -> JsonPrimitive(value.toString()) }
}

/** 계정과 마지막으로 맞춘 설정. [base]가 null이면 아직 한 번도 맞추지 않은 거예요. 값이 null이면 젠의 기본값이에요. */
data class PrefState(val base: Map<String, JsonPrimitive>? = null, val at: String? = null)

/**
 * 설정을 어떻게 맞출지 정해요. 처음에는 젠의 값을 그대로 가져오고, 그다음부터는 바뀐 쪽을 따라요.
 * 양쪽에서 같은 설정을 다르게 바꿨으면 젠을 따라요.
 */
class PrefPlan(val take: Map<String, JsonPrimitive>, val send: Map<String, JsonPrimitive>, val base: Map<String, JsonPrimitive>) {
    companion object {
        /** @param mine 이 폰에서 맞출 수 있는 설정 전부. 기본값이면 JsonNull이에요. [theirs]에 없는 설정은 젠이 맞추지 않기로 한 것이라 건드리지 않아요. */
        fun of(base: Map<String, JsonPrimitive>?, mine: Map<String, JsonPrimitive>, theirs: Map<String, JsonElement>): PrefPlan {
            val take = LinkedHashMap<String, JsonPrimitive>(); val send = LinkedHashMap<String, JsonPrimitive>(); val next = LinkedHashMap<String, JsonPrimitive>()
            for ((name, m) in mine) {
                val t = theirs[name] as? JsonPrimitive ?: continue
                val b = base?.get(name)
                next[name] = if (b != null && !same(m, b) && same(t, b)) { send[name] = m; m } else { if (!same(t, m)) take[name] = t; t }
            }
            return PrefPlan(take, send, next)
        }
    }
}

/** 설정이 저장된 곳. 앱이 맡아요. */
interface PrefHost {
    val prefState: PrefState
    fun mine(): Map<String, JsonPrimitive>
    fun matched(take: Map<String, JsonPrimitive>, state: PrefState)
}

enum class PrefResult { DONE, /** PC 젠이 아직 설정을 올리지 않았어요. */ WAITING, /** PC 젠에서 설정 동기화가 꺼져 있어요. */ OFF }

/** 젠(파이어폭스)의 설정 동기화와 같은 기록을 주고받아요. 기록은 하나뿐이고, 엔소가 모르는 설정은 그대로 돌려줘요. */
class PrefsSync(private val host: PrefHost, private val log: (String) -> Unit = {}) {
    fun run(storage: Storage, syncKey: String, turnOn: Boolean = false): PrefResult {
        repeat(2) { try { return once(storage, syncKey, turnOn) } catch (e: SyncConflictException) { log("다른 기기가 설정을 먼저 올려서 다시 맞춰요") } }
        return once(storage, syncKey, turnOn)
    }

    private fun once(storage: Storage, syncKey: String, turnOn: Boolean): PrefResult {
        storage.open()
        val info = Json.parseToJsonElement(storage.call("GET", "info/collections").body).jsonObject
        if ("meta" !in info || "crypto" !in info) return PrefResult.WAITING
        val was = host.prefState; val stamp = SpacesSync.stamp(info[COLLECTION])
        if (!turnOn && stamp != null && stamp == was.at && was.base != null && host.mine().all { (k, v) -> k !in was.base || same(v, was.base[k]) }) return PrefResult.DONE

        val meta = Meta.read(storage) ?: return PrefResult.WAITING
        if (COLLECTION in meta.declined) { if (!turnOn) return PrefResult.OFF; Meta.turnOn(storage, meta, COLLECTION, VERSION); return PrefResult.WAITING }
        if (stamp == null || meta.version(COLLECTION) != VERSION) return PrefResult.WAITING
        val (keys, _) = storage.keys(COLLECTION, syncKey) ?: return PrefResult.WAITING

        val reply = storage.call("GET", "storage/$COLLECTION?full=1", missingOk = true)
        val all = if (!reply.ok) emptyList() else Json.parseToJsonElement(reply.body).jsonArray.mapNotNull { b ->
            val o = b as? JsonObject ?: return@mapNotNull null
            runCatching { Json.parseToJsonElement(keys.decrypt(o.str("payload").orEmpty())).jsonObject }.getOrNull()?.let { c -> (o.str("id") ?: return@mapNotNull null) to (c.obj("value") ?: return@mapNotNull null) }
        }
        // 프로그램마다 기록이 하나씩이에요. 젠의 설정이 들어 있는 것을 골라요.
        val (id, theirs) = all.filter { (_, v) -> v.keys.any { it.startsWith("zen.") } }.let { zen -> zen.firstOrNull { it.first == ID } ?: zen.firstOrNull() } ?: return PrefResult.WAITING
        var at = reply["X-Last-Modified"] ?: stamp

        val plan = PrefPlan.of(was.base, host.mine(), theirs)
        if (plan.send.isNotEmpty()) {
            val clear = buildJsonObject { put("id", id); put("value", JsonObject(theirs + plan.send)) }
            val bso = buildJsonObject { put("id", id); put("payload", keys.encrypt(clear.toString())) }
            val sent = storage.call("POST", "storage/$COLLECTION", "[$bso]", since = at)
            val o = Json.parseToJsonElement(sent.body).jsonObject
            if (id !in o.strings("success")) throw SyncServerException(sent.status)
            at = sent["X-Last-Modified"] ?: SpacesSync.stamp(o["modified"]) ?: at
        }
        host.matched(plan.take, PrefState(was.base.orEmpty() + plan.base, at))
        log("설정: 가져옴 ${plan.take.size}, 보냄 ${plan.send.size}")
        return PrefResult.DONE
    }

    companion object {
        const val COLLECTION = "prefs"
        const val VERSION = 2
        val ID: String = Base64.getUrlEncoder().encodeToString("{ec8030f7-c20a-464f-9b0e-13a3a9e97384}".toByteArray())
    }
}
