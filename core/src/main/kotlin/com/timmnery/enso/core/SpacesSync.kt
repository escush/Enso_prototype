package com.timmnery.enso.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.json.*

/** 상태를 한 번에 하나씩만 바꾸게 해 주는 쪽. 앱에서는 저장소가 맡아요. */
interface SyncHost {
    fun update(change: (SyncState) -> SyncState): SyncState
}

sealed interface SyncResult {
    data class Done(val received: Int, val sent: Int) : SyncResult
    /** 이 계정으로 PC 젠이 아직 한 번도 동기화하지 않았어요. */
    data object NotSetUp : SyncResult
    /** 아직 PC 젠이 탭 목록을 올리지 않아서 기다려요. */
    data object Waiting : SyncResult
    /** PC 젠에서 사이드바 동기화가 꺼져 있어요. */
    data object SpacesOff : SyncResult
    /** PC 젠이 더 새 형식을 써요. 앱을 업데이트해야 해요. */
    data object NeedsUpdate : SyncResult
}

/** 기본 젠의 spaces 동기화(버전 3)와 같은 기록을 주고받아요. */
class SpacesSync(private val host: SyncHost, private val log: (String) -> Unit = {}) {
    fun run(storage: Storage, syncKey: String, turnOn: Boolean = false): SyncResult {
        repeat(TRIES - 1) {
            try {
                return once(storage, syncKey, turnOn)
            } catch (e: SyncConflictException) {
                log("다른 기기가 먼저 올려서 다시 맞춰요")
            }
        }
        return once(storage, syncKey, turnOn)
    }

    /** 어느 계정인지 확인해요. 다른 계정이면 처음 연결할 때로 돌아가요. */
    fun claim(storage: Storage): SyncState {
        storage.open()
        return host.update { if (it.account == null || it.account == storage.account) it.copy(account = storage.account) else it.leave().copy(account = storage.account) }
    }

    private fun once(storage: Storage, syncKey: String, turnOn: Boolean): SyncResult {
        claim(storage)
        val info = Json.parseToJsonElement(storage.call("GET", "info/collections").body).jsonObject
        if ("meta" !in info || "crypto" !in info) return SyncResult.NotSetUp

        engine(storage, turnOn)?.let { return it }
        val keys = keys(storage, syncKey) ?: return SyncResult.NotSetUp

        val serverTime = stamp(info[COLLECTION])
        var state = host.update { s ->
            // 서버의 시간이 거꾸로 갔으면 비워졌다는 뜻이라 처음부터 다시 맞춰요.
            if (s.lastModified != null && (serverTime == null || later(s.lastModified, serverTime))) s.forgetServer().copy(keysModified = s.keysModified) else s
        }
        var modified = state.lastModified
        var received = 0
        if (serverTime != null && (modified == null || later(serverTime, modified))) {
            val (incoming, at) = download(storage, keys, modified)
            modified = at ?: serverTime
            received = incoming.size
            log("받음 $received")
            // 아직 젠의 스페이스가 안 올라왔으면 다음에 처음부터 다시 받아요.
            state = host.update { s -> s.receive(incoming).let { it.copy(lastModified = if (it.joining) null else modified) } }
        }
        // 처음에는 젠이 기준이에요. 젠의 목록을 받기 전에는 폰의 것을 올리지 않아요.
        if (state.joining) return SyncResult.Waiting
        state = host.update { it.heal() }

        val changes = state.changes()
        val sent = if (changes.isEmpty()) 0 else upload(storage, keys, changes, modified)
        host.update { it.copy(lastSynced = System.currentTimeMillis()) }
        return SyncResult.Done(received, sent)
    }

    /** 계정에 spaces 동기화가 켜져 있는지 봐요. 꺼져 있으면 [turnOn]일 때만 켜요. 켜면 PC 젠에서도 켜져요. */
    private fun engine(storage: Storage, turnOn: Boolean): SyncResult? {
        val meta = Meta.read(storage) ?: return SyncResult.NotSetUp
        val version = meta.version(COLLECTION); val syncId = meta.syncId(COLLECTION)
        if (version > VERSION) return SyncResult.NeedsUpdate
        if (version == VERSION && syncId != null && COLLECTION !in meta.declined) {
            host.update { if (it.syncId == syncId) it else it.forgetServer().copy(syncId = syncId) }
            return null
        }
        if (!turnOn) return SyncResult.SpacesOff
        val fresh = Meta.turnOn(storage, meta, COLLECTION, VERSION)
        host.update { it.forgetServer().copy(syncId = fresh) }
        return null
    }

    private fun keys(storage: Storage, syncKey: String): KeyBundle? {
        val (keys, at) = storage.keys(COLLECTION, syncKey) ?: return null
        host.update { if (it.keysModified != null && it.keysModified != at) it.forgetServer().copy(keysModified = at) else it.copy(keysModified = at) }
        return keys
    }

    private fun download(storage: Storage, keys: KeyBundle, since: String?): Pair<Map<String, Rec?>, String?> {
        val out = LinkedHashMap<String, Rec?>()
        var at: String? = null
        var offset: String? = null
        var unreadable = 0
        do {
            val query = "full=1&sort=oldest&limit=1000" + (since?.let { "&newer=$it" } ?: "") + (offset?.let { "&offset=${enc(it)}" } ?: "")
            val reply = storage.call("GET", "storage/$COLLECTION?$query", since = at.takeIf { offset != null }, missingOk = true)
            if (!reply.ok) break
            at = at ?: reply["X-Last-Modified"]
            for (item in Json.parseToJsonElement(reply.body).jsonArray) {
                val bso = item as? JsonObject ?: continue
                val id = bso.str("id") ?: continue
                try {
                    val clear = Json.parseToJsonElement(keys.decrypt(bso.str("payload").orEmpty())).jsonObject
                    if (clear.str("id").let { it != null && it != id }) { unreadable++; continue }
                    if (clear.bool("deleted")) out[id] = null
                    else out[id] = Rec(id, clear.str("kind") ?: continue, clear.obj("data") ?: continue)
                } catch (e: SyncCryptoException) {
                    unreadable++
                }
            }
            offset = reply["X-Weave-Next-Offset"]
        } while (offset != null)
        if (unreadable > 0 && out.isEmpty()) throw SyncCryptoException("none of $unreadable records could be read")
        if (unreadable > 0) log("읽지 못한 기록 $unreadable")
        return out to at
    }

    private fun upload(storage: Storage, keys: KeyBundle, changes: SyncState.Changes, since: String?): Int {
        val conf = runCatching { Json.parseToJsonElement(storage.call("GET", "info/configuration").body).jsonObject }.getOrNull()
        fun limit(key: String, or: Int) = (conf?.get(key) as? JsonPrimitive)?.intOrNull ?: or
        val maxRecords = limit("max_post_records", 100)
        val maxBytes = minOf(limit("max_post_bytes", 2_000_000), limit("max_request_bytes", 2_000_000))
        val maxOne = limit("max_record_payload_bytes", 256_000)

        val puts = changes.puts.associateBy { it.id }
        val clear = changes.puts.map { it.id to buildJsonObject { put("id", it.id); put("kind", it.kind); put("data", it.data) } } +
            changes.deletes.map { it to buildJsonObject { put("id", it); put("deleted", true) } }
        val chunks = mutableListOf(mutableListOf<String>())
        var size = 0
        for ((id, o) in clear) {
            val payload = keys.encrypt(o.toString())
            if (payload.length > maxOne) { log("너무 커서 올리지 못한 기록 $id"); continue }
            val bso = buildJsonObject { put("id", id); put("payload", payload) }.toString()
            if (chunks.last().isNotEmpty() && (chunks.last().size >= maxRecords || size + bso.length + 2 > maxBytes)) { chunks += mutableListOf<String>(); size = 0 }
            chunks.last() += bso
            size += bso.length + 1
        }
        if (chunks.first().isEmpty()) return 0

        // 여러 번에 나눠 올릴 때는 묶음으로 보내서, 다른 기기가 반만 받는 일이 없게 해요.
        val done = mutableSetOf<String>()
        var batch: String? = null
        var at: String? = null
        for ((i, chunk) in chunks.withIndex()) {
            val path = "storage/$COLLECTION" + when {
                chunks.size == 1 -> ""
                i == 0 -> "?batch=true"
                batch != null -> "?batch=${enc(batch)}" + if (i == chunks.lastIndex) "&commit=true" else ""
                else -> ""
            }
            val reply = storage.call("POST", path, chunk.joinToString(",", "[", "]"), since = at ?: since ?: "0")
            val o = Json.parseToJsonElement(reply.body).jsonObject
            done += o.strings("success")
            if (reply.status == 202) batch = o["batch"]?.jsonPrimitive?.content else at = reply["X-Last-Modified"] ?: stamp(o["modified"])
        }
        host.update { s -> s.uploaded(done.mapNotNull(puts::get), changes.deletes intersect done).copy(lastModified = at ?: s.lastModified) }
        log("보냄 ${done.size}")
        return done.size
    }

    companion object {
        const val COLLECTION = "spaces"
        const val VERSION = 3
        private const val TRIES = 4
        fun later(a: String, b: String) = BigDecimal(a) > BigDecimal(b)
        fun stamp(v: JsonElement?): String? = (v as? JsonPrimitive)?.content?.toBigDecimalOrNull()?.setScale(2, RoundingMode.HALF_UP)?.toPlainString()
    }
}
