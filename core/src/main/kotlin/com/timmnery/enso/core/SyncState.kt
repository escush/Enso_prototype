package com.timmnery.enso.core

import kotlinx.serialization.json.*

/**
 * 저장되는 동기화 상태.
 *
 * @property library 이 기기의 사이드바.
 * @property base 서버에 있다고 마지막으로 확인한 기록들. 무엇이 바뀌었는지는 항상 이것과 비교해서 알아내요.
 * @property starter 처음 켤 때 만든 빈 스페이스. 손대지 않았으면 첫 동기화 때 PC의 스페이스로 바꿔요.
 * @property normalTabs 고정하지 않은 탭도 맞출지. null이면 다른 기기가 맞추고 있을 때만 켜져요.
 */
data class SyncState(
    val library: Library = Library(),
    val base: Map<String, Rec> = emptyMap(),
    val account: String? = null,
    val syncId: String? = null,
    val lastModified: String? = null,
    val keysModified: String? = null,
    val starter: String? = null,
    val normalTabs: Boolean? = null,
    val sawNormalTabs: Boolean = false,
    val lastSynced: Long = 0,
) {
    val syncsNormalTabs: Boolean get() = normalTabs ?: sawNormalTabs

    /** 서버에 관한 것만 잊어요. 이 기기의 데이터는 그대로예요. */
    fun forgetServer() = copy(base = emptyMap(), lastModified = null, keysModified = null)

    /** 서버에 올릴 모양. 맞추지 않는 일반 탭은 빼요. */
    fun projection(): Map<String, Rec> {
        if (syncsNormalTabs) return library.recs
        val held = library.recs.values.filter { it.normal }.map { it.id }.toSet()
        if (held.isEmpty()) return library.recs
        return library.recs.filterKeys { it !in held }.mapValues { (_, rec) ->
            val children = rec.list("children")
            if (children.any(held::contains)) rec.with("children" to children.filterNot(held::contains).json()) else rec
        }
    }

    class Changes(val puts: List<Rec>, val deletes: Set<String>) {
        val size get() = puts.size + deletes.size
        fun isEmpty() = size == 0
    }

    fun changes(): Changes {
        val now = projection()
        return Changes(
            puts = now.values.filter { it.kind in Kind.known && !same(it, base[it.id]) },
            deletes = base.keys.filter { it !in now && it !in library.recs && it in library.tombs }.toSet(),
        )
    }

    /** 사용자가 지우지 않았는데 사라진 기록을 서버 사본에서 되살려요. */
    fun heal(): SyncState {
        val lost = base.filterKeys { it !in library.recs && it !in library.tombs }
        return if (lost.isEmpty()) this else copy(library = library.copy(recs = library.recs + lost))
    }

    fun uploaded(puts: List<Rec>, deletes: Set<String>): SyncState = copy(
        base = base - deletes + puts.associateBy { it.id },
        library = library.copy(tombs = library.tombs.filter { it in base && it !in deletes }.toSet()),
    )

    /** 서버에서 온 기록을 받아들여요. 값이 null이면 지워진 기록이에요. */
    fun receive(incoming: Map<String, Rec?>): SyncState {
        if (incoming.isEmpty()) return this
        val first = base.isEmpty()
        val sees = sawNormalTabs || incoming.values.any { it?.normal == true }
        var lib = library
        val newBase = base.toMutableMap()
        val withNormal = normalTabs ?: sees
        for ((id, rec) in incoming) {
            if (rec == null || rec.kind !in Kind.known || (rec.normal && !withNormal)) continue
            val local = lib[id]
            val before = base[id]
            lib = when {
                local != null -> lib.put(mergeRecord(before, local, rec))
                id in lib.tombs && before != null && !(rec.isTab && rec.str("url") != before.str("url")) -> lib
                else -> lib.put(rec)
            }
            newBase[id] = rec
        }
        val gone = incoming.filterValues { it == null }.keys
        newBase -= gone
        lib = lib.copy(tombs = lib.tombs - gone)
        for (id in gone) if (lib[id]?.kind != Kind.SPACE) lib = lib.copy(recs = lib.recs - id)
        for (id in gone) if (lib[id]?.kind == Kind.SPACE) lib = lib.lostSpace(id)
        if (first) lib = lib.withoutStarter(starter, incoming)
        return copy(library = lib, base = newBase, sawNormalTabs = sees, starter = if (first) null else starter)
    }

    /** 다른 기기에서 지운 스페이스. 남아 있는 탭은 다른 스페이스로 옮기고, 마지막 하나면 지우지 않아요. */
    private fun Library.lostSpace(id: String): Library {
        val next = spaces.firstOrNull { it.id != id }?.id ?: return this
        var out = this
        for (node in pinned(id) + open(id)) out = out.move(node.id, Place(next), pinned = node is Node.Folder || !(node.normal))
        return out.copy(recs = out.recs - id)
    }

    private val Node.normal get() = when (this) {
        is Node.Tab -> rec.normal
        is Node.Split -> rec.normal
        is Node.Folder -> false
    }

    private fun Library.withoutStarter(id: String?, incoming: Map<String, Rec?>): Library {
        if (id == null || this[id] == null || id in incoming || pinned(id).isNotEmpty()) return this
        if (incoming.values.none { it?.kind == Kind.SPACE }) return this
        val out = lostSpace(id)
        val order = out.layout.list("spaces")
        return if (id in order) out.copy(recs = out.recs + (LAYOUT_ID to out.layout.with("spaces" to (order - id).json()))) else out
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("version", 1)
        put("account", account); put("syncId", syncId); put("lastModified", lastModified); put("keysModified", keysModified)
        put("starter", starter); put("normalTabs", normalTabs); put("sawNormalTabs", sawNormalTabs); put("lastSynced", lastSynced)
        put("records", library.recs.values.toJson())
        put("tombs", library.tombs.json())
        put("base", base.values.toJson())
    }

    companion object {
        private fun Collection<Rec>.toJson() = JsonArray(map { JsonObject(mapOf("id" to it.id.json(), "kind" to it.kind.json(), "data" to it.data)) })
        private fun JsonArray?.recs(): Map<String, Rec> = this?.mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            Rec(o.str("id") ?: return@mapNotNull null, o.str("kind") ?: return@mapNotNull null, o.obj("data") ?: return@mapNotNull null)
        }.orEmpty().associateByTo(LinkedHashMap()) { it.id }

        fun fromJson(o: JsonObject) = SyncState(
            library = Library((o["records"] as? JsonArray).recs(), o.strings("tombs").toSet()),
            base = (o["base"] as? JsonArray).recs(),
            account = o.str("account"), syncId = o.str("syncId"), lastModified = o.str("lastModified"), keysModified = o.str("keysModified"),
            starter = o.str("starter"), normalTabs = (o["normalTabs"] as? JsonPrimitive)?.booleanOrNull,
            sawNormalTabs = o.bool("sawNormalTabs"), lastSynced = (o["lastSynced"] as? JsonPrimitive)?.longOrNull ?: 0,
        )

        /** 처음 켰을 때의 상태. */
        fun fresh(name: String): SyncState {
            val id = Library.newSpaceId()
            return SyncState(library = Library().addSpace(name, id = id), starter = id)
        }
    }
}
