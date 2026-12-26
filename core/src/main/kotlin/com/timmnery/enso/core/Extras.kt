package com.timmnery.enso.core

import kotlinx.serialization.json.*

/** PC 젠에 설치된 확장 하나. */
data class PcAddon(val id: String, val on: Boolean)

/** PC 젠이 계정에 올려 둔 확장 목록을 읽어요. 읽기만 하고 고치지 않아요. */
object Extras {
    /** 목록이 없으면(PC에서 확장 동기화를 끔) null이에요. */
    fun read(storage: Storage, syncKey: String): List<PcAddon>? {
        storage.open()
        val info = Json.parseToJsonElement(storage.call("GET", "info/collections").body).jsonObject
        if ("addons" !in info || "crypto" !in info) return null
        val keys = open(storage.call("GET", "storage/crypto/keys").body, KeyBundle.ofSyncKey(syncKey)) ?: return null
        val bundle = KeyBundle.ofPair(keys.obj("collections")?.get("addons") as? JsonArray) ?: KeyBundle.ofPair(keys["default"] as? JsonArray) ?: return null
        val out = LinkedHashMap<String, PcAddon>(); var offset: String? = null
        do {
            val reply = storage.call("GET", "storage/addons?full=1&sort=newest&limit=500" + (offset?.let { "&offset=${enc(it)}" } ?: ""))
            for (item in Json.parseToJsonElement(reply.body).jsonArray) {
                val o = runCatching { open(item.toString(), bundle) }.getOrNull() ?: continue
                val id = o.str("addonID") ?: continue
                if (!o.bool("deleted") && o.str("source") == "amo") out.putIfAbsent(id, PcAddon(id, o.bool("enabled")))
            }
            offset = reply["X-Weave-Next-Offset"]
        } while (offset != null)
        return out.values.toList()
    }

    private fun open(bso: String, keys: KeyBundle): JsonObject? = Json.parseToJsonElement(bso).jsonObject.str("payload")?.let { Json.parseToJsonElement(keys.decrypt(it)).jsonObject }
}
