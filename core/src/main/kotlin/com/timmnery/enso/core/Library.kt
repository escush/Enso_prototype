package com.timmnery.enso.core

import java.util.UUID
import kotlinx.serialization.json.*

/** 사이드바의 한 줄. */
sealed interface Node {
    val id: String

    data class Tab(val rec: Rec) : Node { override val id get() = rec.id }
    data class Folder(val rec: Rec, val children: List<Node>) : Node { override val id get() = rec.id }
    data class Split(val rec: Rec, val tabs: List<Rec>) : Node { override val id get() = rec.id }
}

/** 탭이나 폴더를 놓을 자리. [before]가 null이면 맨 끝이에요. */
data class Place(val space: String, val folder: String? = null, val before: String? = null)

/**
 * 이 기기의 사이드바 전체. 바뀌지 않는 값이고, 고치는 함수는 새 값을 돌려줘요.
 *
 * @property recs 기록들. 고정하지 않은 탭도 `pinned: false` 기록으로 함께 있어요.
 * @property tombs 사용자가 직접 지운 기록의 id. 여기 있는 것만 다른 기기에서도 지워요. 데이터가 사고로 사라졌을 때
 * 다른 기기까지 지워지는 일을 막기 위해서예요.
 */
data class Library(val recs: Map<String, Rec> = emptyMap(), val tombs: Set<String> = emptySet()) {
    operator fun get(id: String?): Rec? = id?.let(recs::get)
    fun kind(kind: String): List<Rec> = recs.values.filter { it.kind == kind }

    val layout: Rec get() = recs[LAYOUT_ID] ?: Rec(LAYOUT_ID, Kind.LAYOUT, JsonObject(mapOf("spaces" to JsonArray(emptyList()), "essentials" to JsonObject(emptyMap()))))
    val containers: List<Rec> get() = kind(Kind.CONTAINER)
    val folders: List<Rec> get() = kind(Kind.FOLDER)
    val tabs: List<Rec> get() = kind(Kind.TAB)
    val spaces: List<Rec> by lazy { ordered(layout.list("spaces"), kind(Kind.SPACE)) }

    private fun ordered(order: List<String>, all: List<Rec>): List<Rec> {
        val left = all.associateByTo(LinkedHashMap()) { it.id }
        return order.mapNotNull(left::remove) + left.values
    }

    // ---- 읽기 ----

    private val splitOf: Map<String, Rec> by lazy {
        kind(Kind.SPLIT).filter { s -> s.list("tabs").count { recs[it]?.isTab == true } >= 2 }
            .flatMap { s -> s.list("tabs").map { it to s } }.toMap()
    }

    fun splitWith(tab: String): Rec? = splitOf[tab]

    /** 폴더가 없어졌으면 스페이스 바로 아래로 봐요. */
    private fun liveFolder(rec: Rec): String? = rec.folder?.takeIf { recs[it]?.kind == Kind.FOLDER && it != rec.id }

    private fun rootSpace(rec: Rec): String? {
        var at = rec
        val seen = mutableSetOf(rec.id)
        while (true) {
            val up = recs[liveFolder(at) ?: break] ?: break
            if (!seen.add(up.id)) break
            at = up
        }
        return (at.space ?: rec.space)?.takeIf { recs[it]?.kind == Kind.SPACE } ?: spaces.firstOrNull()?.id
    }

    fun spaceOf(id: String): String? = recs[id]?.let { if (it.essential) null else rootSpace(splitOf[id] ?: it) }

    private val bySpot: Map<Pair<String?, String?>, List<Rec>> by lazy {
        recs.values.filter {
            when (it.kind) {
                Kind.FOLDER -> true
                Kind.SPLIT -> splitOf[it.list("tabs").firstOrNull { t -> t in splitOf }]?.id == it.id
                Kind.TAB -> !it.essential && it.id !in splitOf
                else -> false
            }
        }.groupBy { rec -> liveFolder(rec).let { f -> if (f == null) rootSpace(rec) to null else null to f } }
    }

    private fun nodes(order: List<String>, all: List<Rec>, depth: Int): List<Node> = ordered(order, all).mapNotNull { rec ->
        when (rec.kind) {
            Kind.FOLDER -> Node.Folder(rec, if (depth > 8) emptyList() else inFolder(rec.id, depth + 1))
            Kind.SPLIT -> Node.Split(rec, rec.list("tabs").mapNotNull(recs::get).filter { it.isTab })
            else -> Node.Tab(rec)
        }
    }

    fun inFolder(id: String, depth: Int = 0): List<Node> = nodes(recs[id]?.list("children").orEmpty(), bySpot[null to id].orEmpty(), depth)

    private fun isNormal(node: Node) = when (node) {
        is Node.Tab -> node.rec.normal
        is Node.Split -> node.rec.normal
        is Node.Folder -> false
    }

    private fun top(space: String): List<Node> = nodes(recs[space]?.list("children").orEmpty(), bySpot[space to null].orEmpty(), 0)
    fun pinned(space: String): List<Node> = top(space).filterNot(::isNormal)
    fun open(space: String): List<Node> = top(space).filter(::isNormal)

    /**
     * 이 스페이스에서 보이는 에센셜. 젠처럼 컨테이너마다 따로 보여요. 어떤 스페이스의 컨테이너와도 맞지 않는 것은
     * 숨겨져 버리지 않게 모든 스페이스에서 보여줘요.
     */
    fun essentials(space: String?): List<Rec> {
        val all = tabs.filter { it.essential }
        val order = layout.data.obj("essentials")
        val sorted = ordered(order?.keys.orEmpty().flatMap { order!!.strings(it) }, all)
        val used = spaces.map { it.str("containerGuid") }.toSet()
        val mine = recs[space]?.str("containerGuid")
        return sorted.filter { val c = it.str("containerGuid"); c == mine || c !in used }
    }

    // ---- 고치기 ----

    fun put(rec: Rec) = copy(recs = recs + (rec.id to rec), tombs = tombs - rec.id)
    fun edit(id: String, change: (Rec) -> Rec): Library = recs[id]?.let { put(change(it)) } ?: this
    fun edit(id: String, vararg changes: Pair<String, JsonElement>) = edit(id) { it.with(*changes) }

    private fun drop(ids: Collection<String>): Library = copy(recs = recs - ids.toSet(), tombs = tombs + ids.filter { it in recs })

    private fun Library.unlist(id: String): Library {
        var out = this
        for (rec in recs.values) {
            if ((rec.kind == Kind.SPACE || rec.kind == Kind.FOLDER) && id in rec.list("children")) {
                out = out.put(rec.with("children" to (rec.list("children") - id).json()))
            }
        }
        val all = out.layout.data.obj("essentials")
        if (all != null && all.values.any { it is JsonArray && id in it.strings() }) {
            val left = all.mapValues { (_, v) -> ((v as? JsonArray).strings() - id).json() }.filterValues { it.isNotEmpty() }
            out = out.put(out.layout.with("essentials" to JsonObject(left)))
        }
        return out
    }

    /** 나눠 보기에서 빼요. 한 개만 남으면 나눠 보기를 없애고 남은 탭을 그 자리에 둬요. */
    private fun Library.unsplit(id: String): Library {
        val split = recs.values.firstOrNull { it.kind == Kind.SPLIT && id in it.list("tabs") } ?: return this
        val left = split.list("tabs") - id
        if (left.size >= 2) return put(split.with("tabs" to left.json()))
        var out = this
        for (rec in recs.values) {
            val children = rec.list("children")
            val at = children.indexOf(split.id)
            if (at >= 0) out = out.put(rec.with("children" to (children.take(at) + left + children.drop(at + 1)).json()))
        }
        for (tab in left) out = out.edit(tab, "workspaceUuid" to split.space.json(), "folderId" to split.folder.json())
        return out.drop(listOf(split.id))
    }

    private fun Library.list(parent: String, id: String, before: String?): Library = edit(parent) { rec ->
        // 목록에 없던 것까지 지금 보이는 순서로 적은 다음 끼워 넣어요.
        val shown = (if (rec.kind == Kind.SPACE) top(parent) else inFolder(parent)).map { it.id }
        val now = (shown + rec.list("children").filterNot(shown::contains)).filterNot { it == id }
        val at = before?.let(now::indexOf)?.takeIf { it >= 0 }
        rec.with("children" to (if (at == null) now + id else now.take(at) + id + now.drop(at)).json())
    }

    fun addSpace(name: String, icon: String? = null, theme: JsonElement = JsonNull, container: String? = null, id: String = newSpaceId()): Library {
        val rec = Rec(id, Kind.SPACE, JsonObject(mapOf("uuid" to id.json(), "name" to name.json(), "icon" to icon.json(),
            "theme" to theme, "containerGuid" to container.json(), "children" to JsonArray(emptyList()))))
        return put(rec).put(layout.with("spaces" to (spaces.map { it.id } + id).json()))
    }

    fun moveSpace(id: String, to: Int): Library {
        val rest = spaces.map { it.id } - id
        return put(layout.with("spaces" to (rest.take(to) + id + rest.drop(to)).json()))
    }

    /** 스페이스와 그 안의 것을 모두 지워요. 마지막 하나는 지우지 않아요. */
    fun removeSpace(id: String): Library {
        if (spaces.size <= 1 || recs[id]?.kind != Kind.SPACE) return this
        val inside = recs.values.filter { it.kind != Kind.SPACE && it.kind != Kind.CONTAINER && it.kind != Kind.LAYOUT && !it.essential && spaceOf(it.id) == id }
        return drop(inside.map { it.id } + id).let { it.put(it.layout.with("spaces" to (it.layout.list("spaces") - id).json())) }
    }

    fun addTab(url: String, title: String, place: Place, pinned: Boolean, icon: String = "", container: String? = null, id: String = newTabId()): Library {
        val rec = Rec(id, Kind.TAB, JsonObject(mapOf("tabId" to id.json(), "url" to url.json(), "title" to title.json(), "icon" to icon.json(),
            "containerGuid" to container.json(), "essential" to false.json(), "pinned" to pinned.json(), "workspaceUuid" to place.space.json(),
            "folderId" to place.folder.json(), "staticLabel" to JsonNull, "hasStaticIcon" to false.json(), "defaultContainer" to false.json())))
        return put(rec).run { list(place.folder ?: place.space, id, place.before) }
    }

    fun addEssential(url: String, title: String, icon: String = "", container: String? = null, id: String = newTabId()): Library {
        val at = spaces.firstOrNull()?.id ?: return this
        return addTab(url, title, Place(at), true, icon, container, id).toEssential(id)
    }

    fun toEssential(id: String, before: String? = null): Library {
        val rec = recs[id]?.takeIf { it.isTab } ?: return this
        val out = unsplit(id).unlist(id).edit(id, "essential" to true.json(), "pinned" to true.json(), "workspaceUuid" to JsonNull, "folderId" to JsonNull)
        val key = rec.str("containerGuid") ?: DEFAULT_ESSENTIALS
        val all = out.layout.data.obj("essentials") ?: JsonObject(emptyMap())
        val now = all.strings(key)
        val at = before?.let(now::indexOf)?.takeIf { it >= 0 } ?: now.size
        return out.put(out.layout.with("essentials" to JsonObject(all + (key to (now.take(at) + id + now.drop(at)).json()))))
    }

    /** 탭, 폴더, 나눠 보기를 다른 자리로 옮겨요. 폴더에는 고정 탭만 들어가요. */
    fun move(id: String, place: Place, pinned: Boolean = true): Library {
        val rec = recs[id] ?: return this
        if (recs[place.space]?.kind != Kind.SPACE || place.before == id) return this
        if (rec.kind == Kind.FOLDER && place.folder != null && (place.folder == id || within(place.folder, id))) return this
        val folder = place.folder?.takeIf { recs[it]?.kind == Kind.FOLDER }
        val base = if (rec.isTab) unsplit(id) else this
        val parentKey = if (rec.kind == Kind.FOLDER) "parentFolderId" else "folderId"
        var out = base.unlist(id).edit(id, "workspaceUuid" to place.space.json(), parentKey to folder.json())
        if (rec.isTab) out = out.edit(id, "essential" to false.json(), "pinned" to (pinned || folder != null).json())
        if (rec.kind == Kind.SPLIT) {
            out = out.edit(id, "pinned" to (pinned || folder != null).json())
            for (tab in rec.list("tabs")) out = out.edit(tab, "workspaceUuid" to place.space.json(), "folderId" to folder.json(), "pinned" to (pinned || folder != null).json())
        }
        if (rec.kind == Kind.FOLDER) for (inner in recs.values) {
            if (inner.id != id && inner.kind != Kind.SPACE && within(inner.id, id)) out = out.edit(inner.id, "workspaceUuid" to place.space.json())
        }
        return out.run { list(folder ?: place.space, id, place.before) }
    }

    private fun within(id: String, folder: String): Boolean {
        var at = recs[id]?.let { splitOf[id] ?: it }
        val seen = mutableSetOf<String>()
        while (at != null && seen.add(at.id)) {
            val up = at.folder ?: return false
            if (up == folder) return true
            at = recs[up]
        }
        return false
    }

    /**
     * [tabs]를 한 화면에 나란히 봐요. 첫 탭이 있던 자리에 묶음이 놓이고, 이미 나눠 보는 탭이면 거기에 더해요.
     * [grid]는 젠이 쓰는 값이에요: vsep(좌우), hsep(위아래), grid(격자).
     */
    fun split(tabs: List<String>, grid: String, id: String = newFolderId()): Library {
        val first = this[tabs.firstOrNull()]?.takeIf { it.isTab && !it.essential } ?: return this
        val now = splitOf[first.id]
        val all = ((now?.list("tabs") ?: listOf(first.id)) + tabs.drop(1).filter { t -> this[t].let { it != null && it.isTab && !it.essential } }).distinct().take(MAX_SPLIT)
        if (all.size < 2) return this
        val space = spaceOf(first.id) ?: return this
        val home = now ?: first
        var out = this
        for (t in all) if (t != first.id && t !in now?.list("tabs").orEmpty()) out = out.unsplit(t).unlist(t)
        val shared = arrayOf("workspaceUuid" to space.json(), "folderId" to liveFolder(home).json(), "pinned" to (!home.normal).json())
        for (t in all) out = out.edit(t, *shared)
        if (now != null) return out.edit(now.id, "tabs" to all.json(), "gridType" to grid.json())
        val rec = Rec(id, Kind.SPLIT, JsonObject(mapOf("splitId" to id.json(), "gridType" to grid.json(), "tabs" to all.json()) + shared))
        val parent = liveFolder(first) ?: space
        val shown = (if (liveFolder(first) == null) top(space) else inFolder(parent)).map { it.id }
        val order = (shown + this[parent]!!.list("children").filterNot(shown::contains)).filter { it == first.id || it !in all }.map { if (it == first.id) id else it }
        return out.put(rec).edit(parent, "children" to order.json())
    }

    /** 나눠 보기에서 이 탭만 빼서 바로 아래에 둬요. */
    fun leaveSplit(tab: String): Library {
        val split = splitOf[tab] ?: return this
        val space = spaceOf(tab) ?: return this
        val folder = liveFolder(split); val pinned = !split.normal
        val rest = split.list("tabs") - tab
        val out = unsplit(tab)
        val anchor = if (rest.size >= 2) split.id else rest.firstOrNull()
        val list = (if (folder != null) out.inFolder(folder) else if (pinned) out.pinned(space) else out.open(space)).map { it.id }.filterNot { it == tab }
        return out.move(tab, Place(space, folder, list.getOrNull(list.indexOf(anchor) + 1)), pinned)
    }

    /** 나눠 보기를 끝내요. 탭은 모두 남고, 보던 순서대로 나란히 놓여요. */
    fun endSplit(tab: String): Library = splitOf[tab]?.list("tabs").orEmpty().drop(1).reversed().fold(this) { l, t -> l.leaveSplit(t) }

    /** 나눠 본 칸의 순서를 뒤집어요. 두 칸이면 서로 자리를 바꿔요. */
    fun swapSplit(tab: String): Library = splitOf[tab]?.let { edit(it.id, "tabs" to it.list("tabs").reversed().json()) } ?: this

    fun removeTab(id: String): Library = recs[id]?.takeIf { it.isTab }?.let { unsplit(id).unlist(id).run { drop(listOf(id)) } } ?: this

    fun addFolder(name: String, place: Place, tabs: List<String> = emptyList(), id: String = newFolderId()): Library {
        val rec = Rec(id, Kind.FOLDER, JsonObject(mapOf("folderId" to id.json(), "name" to name.json(), "icon" to JsonNull, "workspaceUuid" to place.space.json(),
            "parentFolderId" to place.folder.json(), "live" to JsonNull, "children" to JsonArray(emptyList()))))
        var out = put(rec).run { list(place.folder ?: place.space, id, place.before) }
        for (tab in tabs) out = out.move(tab, Place(place.space, id))
        return out
    }

    /** 폴더를 지워요. [keepTabs]면 안의 것은 폴더가 있던 자리로 꺼내요. */
    fun removeFolder(id: String, keepTabs: Boolean): Library {
        val rec = recs[id]?.takeIf { it.kind == Kind.FOLDER } ?: return this
        val space = spaceOf(id) ?: return this
        if (!keepTabs) {
            val inside = recs.values.filter { it.kind != Kind.SPACE && it.id != id && !it.essential && within(it.id, id) }.map { it.id }
            return unlist(id).run { drop(inside + id) }
        }
        var out = this
        for (node in inFolder(id)) out = out.move(node.id, Place(space, liveFolder(rec), id))
        return out.run { unlist(id) }.run { drop(listOf(id)) }
    }

    companion object {
        const val MAX_SPLIT = 4
        fun newSpaceId() = "{${UUID.randomUUID()}}"
        fun newTabId() = "${System.currentTimeMillis()}-${UUID.randomUUID()}"
        fun newFolderId() = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}"
    }
}
