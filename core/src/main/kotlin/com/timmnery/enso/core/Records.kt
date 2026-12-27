package com.timmnery.enso.core

import kotlinx.serialization.json.*

/** 젠의 spaces 동기화 기록 종류. */
object Kind {
    const val CONTAINER = "container"
    const val SPACE = "space"
    const val TAB = "tab"
    const val FOLDER = "folder"
    const val SPLIT = "split"
    const val LAYOUT = "layout"
    val known = setOf(CONTAINER, SPACE, TAB, FOLDER, SPLIT, LAYOUT)
}

const val LAYOUT_ID = "layout"
const val DEFAULT_ESSENTIALS = "default"

/**
 * 동기화 기록 하나. [data]는 젠이 쓴 모양 그대로 들고 있어요. 이 앱이 모르는 항목도 지우지 않고 그대로 돌려주기 위해서예요.
 */
data class Rec(val id: String, val kind: String, val data: JsonObject) {
    fun str(key: String): String? = data.str(key)
    fun bool(key: String): Boolean = data.bool(key)
    fun list(key: String): List<String> = data.strings(key)
    fun with(vararg changes: Pair<String, JsonElement>): Rec = copy(data = JsonObject(data + changes))

    val isTab get() = kind == Kind.TAB
    val essential get() = isTab && bool("essential")
    /** 젠은 `pinned`가 false일 때만 일반 탭으로 봐요. 닫을 때 목록에서 지워도 되는 것은 일반 탭뿐이라, 에센셜은 어떤 기록이 와도 빼요. */
    val normal get() = (isTab || kind == Kind.SPLIT) && !bool("essential") && data["pinned"].let { it is JsonPrimitive && it.booleanOrNull == false }
    /** 모바일 스페이스인지. */
    val mobile get() = kind == Kind.SPACE && Library.isMobile(id)
    val space get() = if (kind == Kind.SPACE) id else str("workspaceUuid")
    val folder get() = if (kind == Kind.FOLDER) str("parentFolderId") else str("folderId")
}

fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.bool(key: String): Boolean = (get(key) as? JsonPrimitive)?.booleanOrNull == true
fun JsonObject.strings(key: String): List<String> = (get(key) as? JsonArray).strings()
fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
fun JsonArray?.strings(): List<String> = this?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty()
fun Collection<String>.json(): JsonArray = JsonArray(map(::JsonPrimitive))
fun String?.json(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull
fun Boolean.json(): JsonElement = JsonPrimitive(this)

/** 뜻이 같은지 비교해요. 없는 값과 null, 1과 1.0은 같게 봐요. */
fun same(a: JsonElement?, b: JsonElement?): Boolean {
    val x = a ?: JsonNull
    val y = b ?: JsonNull
    return when {
        x is JsonNull || y is JsonNull -> x is JsonNull && y is JsonNull
        x is JsonObject && y is JsonObject -> (x.keys + y.keys).all { same(x[it], y[it]) }
        x is JsonArray && y is JsonArray -> x.size == y.size && x.indices.all { same(x[it], y[it]) }
        x is JsonPrimitive && y is JsonPrimitive ->
            x == y || (!x.isString && !y.isString && x.doubleOrNull != null && x.doubleOrNull == y.doubleOrNull)
        else -> false
    }
}

fun same(a: Rec?, b: Rec?): Boolean =
    if (a == null || b == null) a == null && b == null else a.id == b.id && a.kind == b.kind && same(a.data, b.data)
