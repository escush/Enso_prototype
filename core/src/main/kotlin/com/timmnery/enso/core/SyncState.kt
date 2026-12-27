package com.timmnery.enso.core

import kotlinx.serialization.json.*

/**
 * 저장되는 동기화 상태.
 *
 * @property library 이 기기의 사이드바.
 * @property base 서버에 있다고 마지막으로 확인한 기록들. 무엇이 바뀌었는지는 항상 이것과 비교해서 알아내요.
 * @property joining 연결한 뒤 아직 PC 젠의 목록을 받지 못했으면 true. 처음에는 젠이 기준이라, 받을 때까지 폰의 것은 올리지 않아요.
 * @property normalTabs 고정하지 않은 탭도 맞출지. null이면 다른 기기가 맞추고 있을 때만 켜져요.
 */
data class SyncState(
    val library: Library = Library(),
    val base: Map<String, Rec> = emptyMap(),
    val account: String? = null,
    val syncId: String? = null,
    val lastModified: String? = null,
    val keysModified: String? = null,
    val joining: Boolean = true,
    val normalTabs: Boolean? = null,
    val sawNormalTabs: Boolean = false,
    val lastSynced: Long = 0,
) {
    val syncsNormalTabs: Boolean get() = normalTabs ?: sawNormalTabs

    /** 서버에 관한 것만 잊어요. 이 기기의 데이터는 그대로예요. */
    fun forgetServer() = copy(base = emptyMap(), lastModified = null, keysModified = null)

    /** 연결을 끊거나 다른 계정으로 바꿨을 때. 다시 연결하면 그 계정의 젠이 기준이 돼요. */
    fun leave() = forgetServer().copy(account = null, syncId = null, joining = true, normalTabs = null, sawNormalTabs = false)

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
        if (joining) return Changes(emptyList(), emptySet())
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
        if (joining) return if (incoming.values.none { it?.kind == Kind.SPACE }) this else join(incoming.values.filterNotNull())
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
        return copy(library = lib, base = newBase, sawNormalTabs = sees)
    }

    /**
     * 처음 연결할 때: 젠의 스페이스, 에센셜, 고정 탭, 폴더를 그대로 가져와요. 폰에만 있던 것은 잃어버리지 않게
     * 모바일 스페이스로 모아요. PC 젠에는 모바일 스페이스가 더해질 뿐, 원래 있던 것은 바뀌지 않아요.
     */
    private fun join(theirs: List<Rec>): SyncState {
        val sees = sawNormalTabs || theirs.any { it.normal }
        val got = theirs.filter { it.kind in Kind.known && (!it.normal || (normalTabs ?: sees)) }.associateBy { it.id }
        var lib = Library(got)
        val containers = lib.containers.map { it.id }.toSet()
        fun Rec.clean() = with("containerGuid" to str("containerGuid")?.takeIf { it in containers }.json())
        for (s in library.spaces) if (s.mobile && lib[s.id] == null) lib = lib.addSpace(s.str("name").orEmpty(), s.str("icon"), s.data["theme"] ?: JsonNull, id = s.id)
        val home = lib.spaces.firstOrNull { it.mobile }?.id ?: lib.spaces.first().id
        /** 모바일 스페이스에는 폴더와 고정까지 있던 모양대로, PC의 스페이스에는 고정하지 않은 탭으로 놓아요. */
        fun keep(node: Node, space: String, folder: String?) {
            val pin = Library.isMobile(space)
            when (node) {
                is Node.Tab -> if (node.id !in got) lib = lib.put(node.rec.clean()).move(node.id, Place(space, folder.takeIf { pin }), pinned = pin && !node.rec.normal)
                is Node.Split -> if (pin && node.id !in got && node.tabs.none { it.id in got }) lib = node.tabs.fold(lib) { l, t -> l.put(t.clean()) }.put(node.rec).move(node.id, Place(space, folder), pinned = !node.rec.normal)
                    else node.tabs.forEach { keep(Node.Tab(it), space, folder) }
                is Node.Folder -> {
                    if (pin && node.id !in got) lib = lib.put(node.rec.with("children" to JsonArray(emptyList()))).move(node.id, Place(space, folder))
                    node.children.forEach { keep(it, lib.spaceOf(node.id) ?: space, node.id.takeIf { id -> lib[id] != null }) }
                }
            }
        }
        for (rec in library.tabs) if (rec.essential) keep(Node.Tab(rec), home, null)
        for (s in library.spaces) for (node in library.pinned(s.id) + library.open(s.id)) keep(node, s.id.takeIf { lib[it]?.kind == Kind.SPACE } ?: home, null)
        return copy(library = lib, base = got, sawNormalTabs = sees, joining = false)
    }

    /** 다른 기기에서 지운 스페이스. 남아 있는 탭은 다른 스페이스로 옮기고, 마지막 하나면 지우지 않아요. */
    private fun Library.lostSpace(id: String): Library {
        val next = spaces.filter { it.id != id }.let { all -> all.firstOrNull { it.mobile == Library.isMobile(id) } ?: all.firstOrNull() }?.id ?: return this
        var out = this
        for (node in pinned(id) + open(id)) out = out.move(node.id, Place(next), pinned = node is Node.Folder || !(node.normal))
        return out.copy(recs = out.recs - id)
    }

    private val Node.normal get() = when (this) {
        is Node.Tab -> rec.normal
        is Node.Split -> rec.normal
        is Node.Folder -> false
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("version", 1)
        put("account", account); put("syncId", syncId); put("lastModified", lastModified); put("keysModified", keysModified)
        put("joining", joining); put("normalTabs", normalTabs); put("sawNormalTabs", sawNormalTabs); put("lastSynced", lastSynced)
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
            joining = (o["joining"] as? JsonPrimitive)?.booleanOrNull ?: (o.str("account") == null), normalTabs = (o["normalTabs"] as? JsonPrimitive)?.booleanOrNull,
            sawNormalTabs = o.bool("sawNormalTabs"), lastSynced = (o["lastSynced"] as? JsonPrimitive)?.longOrNull ?: 0,
        )

        /** 처음 켰을 때의 상태. 모바일 스페이스 하나로 시작하고, 연결하면 PC 젠의 스페이스가 더해져요. */
        fun fresh(name: String) = SyncState(library = Library().addSpace(name, Library.MOBILE_ICON, id = Library.MOBILE))
    }
}
