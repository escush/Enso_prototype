package com.timmnery.enso.core

import kotlinx.serialization.json.*

/**
 * 순서가 있는 목록의 3방향 병합. [base]는 마지막으로 맞춘 목록, [local]은 이 기기, [remote]는 서버예요.
 * 양쪽에서 더한 것은 모두 남고, 이 기기에서 뺀 것은 빠져요. 순서는 한쪽만 바꿨으면 바꾼 쪽, 둘 다 바꿨으면 서버 쪽을 따라요.
 */
fun mergeOrder(base: List<String>, local: List<String>, remote: List<String>): List<String> {
    val inBase = base.toSet()
    val inLocal = local.toSet()
    val inRemote = remote.toSet()
    val removedHere = inBase - inLocal
    val removedThere = inBase - inRemote
    val shared = inBase intersect inLocal intersect inRemote
    val movedHere = base.filter { it in shared } != local.filter { it in shared }
    val movedThere = base.filter { it in shared } != remote.filter { it in shared }
    val (first, second) = if (movedHere && !movedThere) local to remote else remote to local
    val result = first.filter { it !in removedHere && it !in removedThere || it !in inBase }.distinct().toMutableList()
    val have = result.toMutableSet()
    second.forEachIndexed { i, id ->
        if (id in have || id in inBase) return@forEachIndexed
        // 이 항목 바로 앞에 있던 것 뒤에 넣어요.
        val before = (i - 1 downTo 0).firstOrNull { second[it] in have }
        val at = before?.let { result.indexOf(second[it]) + 1 } ?: if (base.isEmpty()) result.size else 0
        result.add(at, id)
        have += id
    }
    return result
}

private val orderKeys = setOf("children", "tabs", "spaces")

/** 기록 하나의 3방향 병합. 항목마다 이 기기에서만 바뀐 것은 이 기기 값을, 나머지는 서버 값을 써요. */
fun mergeRecord(base: Rec?, local: Rec, remote: Rec): Rec {
    if (local.kind != remote.kind) return remote
    val b = base?.takeIf { it.kind == remote.kind }?.data ?: JsonObject(emptyMap())
    return remote.copy(data = mergeData(b, local.data, remote.data, hasBase = base != null))
}

private fun mergeData(base: JsonObject, local: JsonObject, remote: JsonObject, hasBase: Boolean): JsonObject {
    val out = LinkedHashMap<String, JsonElement>()
    for (key in remote.keys + local.keys) {
        val b = base[key]
        val l = local[key]
        val r = remote[key]
        out[key] = when {
            key in orderKeys && (l is JsonArray || r is JsonArray) ->
                mergeOrder((b as? JsonArray).strings(), (l as? JsonArray).strings(), (r as? JsonArray).strings()).json()
            key == "essentials" && (l is JsonObject || r is JsonObject) -> mergeEssentials(b as? JsonObject, l as? JsonObject, r as? JsonObject)
            hasBase && same(b, r) -> l ?: JsonNull
            else -> r ?: if (hasBase) JsonNull else l ?: JsonNull
        }
    }
    return JsonObject(out)
}

private fun mergeEssentials(base: JsonObject?, local: JsonObject?, remote: JsonObject?): JsonObject {
    val out = LinkedHashMap<String, JsonElement>()
    for (key in remote?.keys.orEmpty() + local?.keys.orEmpty()) {
        val merged = mergeOrder(base?.strings(key).orEmpty(), local?.strings(key).orEmpty(), remote?.strings(key).orEmpty())
        if (merged.isNotEmpty()) out[key] = merged.json()
    }
    return JsonObject(out)
}
