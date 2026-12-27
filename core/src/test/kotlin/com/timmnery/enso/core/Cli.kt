package com.timmnery.enso.core

import java.io.File
import kotlinx.serialization.json.*

/** 시험용: 명령을 한 줄씩 받아 실행하는 가상의 폰. 결과는 한 줄 JSON으로 돌려줘요. */
class FileHost(private val file: File) : SyncHost {
    var state = if (file.exists()) SyncState.fromJson(Json.parseToJsonElement(file.readText()).jsonObject) else SyncState.fresh("내 스페이스")
    @Synchronized override fun update(change: (SyncState) -> SyncState): SyncState = change(state).also { if (it !== state) { state = it; file.writeText(it.toJson().toString()) } }
    fun lib(change: (Library) -> Library) = update { it.copy(library = change(it.library)) }
}

val Rec.shown: String get() = str("staticLabel") ?: str("title").orEmpty()

fun Node.show(): JsonElement = when (this) {
    is Node.Tab -> JsonPrimitive((if (rec.normal) "~" else "") + rec.shown)
    is Node.Split -> JsonPrimitive("[" + tabs.joinToString("|") { it.shown } + "]")
    is Node.Folder -> buildJsonObject { put(rec.str("name").orEmpty(), JsonArray(children.map { it.show() })) }
}

fun Library.show(): JsonObject = buildJsonObject {
    for (s in spaces) put(s.str("name").orEmpty() + (s.str("icon")?.let { " $it" } ?: ""), buildJsonObject {
        put("essentials", JsonArray(essentials(s.id).map { JsonPrimitive(it.shown) }))
        put("pinned", JsonArray(pinned(s.id).map { it.show() }))
        put("open", JsonArray(open(s.id).map { it.show() }))
    })
}

/** 시험용 설정 저장소. */
class PrefBox(var all: Map<String, JsonPrimitive>) : PrefHost {
    override var prefState = PrefState()
    override fun mine() = all
    override fun matched(take: Map<String, JsonPrimitive>, state: PrefState) { all = all + take; prefState = state }
}

fun main(args: Array<String>) {
    val (path, server, key) = args
    val host = FileHost(File(path))
    val sync = SpacesSync(host) { System.err.println(it) }
    val storage = Storage(UrlHttp, SyncAuth("1-abc", "good-phone", key, server))
    val box = PrefBox(emptyMap()); val prefs = PrefsSync(box) { System.err.println(it) }
    fun tab(title: String) = host.state.library.tabs.first { it.str("title") == title }.id
    fun space(name: String) = host.state.library.spaces.first { it.str("name") == name }.id
    fun folder(name: String) = host.state.library.folders.first { it.str("name") == name }.id
    fun place(o: JsonObject) = Place(o.str("space")?.let(::space) ?: host.state.library.spaces.first().id, o.str("folder")?.let(::folder), o.str("before")?.let(::tab))
    for (line in generateSequence(::readLine)) {
        val o = Json.parseToJsonElement(line).jsonObject
        val reply: JsonElement = try {
            when (o.str("do")) {
                "sync" -> JsonPrimitive(sync.run(storage, key, o.bool("on")).toString())
                "show" -> host.state.library.show()
                "set" -> { box.all += o["prefs"]!!.jsonObject.mapValues { it.value.jsonPrimitive }; JsonObject(box.all) }
                "prefs" -> { val r = prefs.run(storage, key, o.bool("on")); buildJsonObject { put("result", r.toString()); put("all", JsonObject(box.all)) } }
                "boxes" -> JsonArray(host.state.library.containers.map { JsonPrimitive((it.str("name") ?: "?") + ":" + it.id.take(8) + ":" + it.str("color") + ":" + it.str("icon")) })
                "raw" -> host.state.toJson()
                "look" -> { val l = Look.of(o["theme"], o.bool("dark")); val w = 400.0; val h = 300.0
                    buildJsonObject { put("dark", l.dark); put("accent", JsonArray(l.accent.map { JsonPrimitive(it) })); put("text", JsonArray(l.text.map { JsonPrimitive(it) }))
                        put("px", JsonArray(listOf(.05, .25, .5, .75, .95).flatMap { v -> listOf(.05, .25, .5, .75, .95).map { u -> JsonArray(l.at(u, v, w, h).map { JsonPrimitive(it) }) } })) } }
                "normal" -> { host.update { it.copy(normalTabs = o.bool("on")) }; JsonPrimitive("ok") }
                else -> {
                    host.lib { l ->
                        when (o.str("do")) {
                            "addTab" -> l.addTab(o.str("url")!!, o.str("title")!!, place(o), !o.bool("normal"), container = o.str("container"))
                            "essential" -> l.toEssential(tab(o.str("tab")!!), o.str("before")?.let(::tab))
                            "addEssential" -> l.addEssential(o.str("url")!!, o.str("title")!!, container = o.str("container"))
                            "move" -> l.move(tab(o.str("tab")!!), place(o), !o.bool("normal"))
                            "moveFolder" -> l.move(folder(o.str("name")!!), place(o))
                            "removeTab" -> l.removeTab(tab(o.str("tab")!!))
                            "rename" -> l.edit(tab(o.str("tab")!!), "staticLabel" to o.str("to").json())
                            "addFolder" -> l.addFolder(o.str("name")!!, place(o), o.strings("tabs").map(::tab))
                            "renameFolder" -> l.edit(folder(o.str("name")!!), "name" to o.str("to").json())
                            "removeFolder" -> l.removeFolder(folder(o.str("name")!!), o.bool("keep"))
                            "addSpace" -> l.addSpace(o.str("name")!!, o.str("icon"), o["theme"] ?: JsonNull, o.str("container"))
                            "renameSpace" -> l.edit(space(o.str("space")!!), "name" to o.str("to").json())
                            "removeSpace" -> l.removeSpace(space(o.str("space")!!))
                            "moveSpace" -> l.moveSpace(space(o.str("space")!!), o["to"]!!.jsonPrimitive.int)
                            else -> error("?")
                        }
                    }
                    JsonPrimitive("ok")
                }
            }
        } catch (e: Exception) {
            JsonPrimitive("error ${e.javaClass.simpleName}: ${e.message}")
        }
        println(reply)
    }
}
