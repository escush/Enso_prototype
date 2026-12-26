package com.timmnery.enso.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 광고 필터 목록을 두 갈래로 나눠요.
 * 요청을 막는 규칙은 그대로 엔진에 넘기고, 화면에서 자리를 지우는 규칙은 사이트마다 바로 찾을 수 있게 묶어요.
 */
class Filters(
    /** 엔진에 넘긴 규칙의 수. */
    val net: Int,
    /** 모든 사이트에서 지울 자리. 예외가 있는 것은 [some]에 따로 둬요. */
    val wide: Set<String>, val some: Set<String>,
    /** 사이트마다 지울 자리와, 지우면 안 되는 자리. */
    val hosts: Map<String, Set<String>>, val but: Map<String, Set<String>>,
    /** 모든 사이트용 규칙을 쓰지 않는 사이트와, 아무것도 지우지 않는 사이트. */
    val quiet: Set<String>, val none: Set<String>,
) {
    /** 앱 안의 작은 확장이 읽을 묶음. */
    fun veil(): JsonObject = buildJsonObject {
        fun lines(all: Set<String>) = JsonPrimitive(all.joinToString("\n"))
        put("wide", lines(wide)); put("some", lines(some))
        put("hosts", JsonObject(hosts.mapValues { lines(it.value) })); put("but", JsonObject(but.mapValues { lines(it.value) }))
        put("quiet", JsonArray(quiet.map(::JsonPrimitive))); put("none", JsonArray(none.map(::JsonPrimitive)))
    }

    companion object {
        private val HOSTS = Regex("""^(?:0\.0\.0\.0|127\.0\.0\.1)\s+([\w.-]+\.[\w-]+)\s*(?:#.*)?$""")
        private val WHOLE = Regex("""^@@\|\|([\w.-]+)\^?$""")
        /** 브라우저가 바로 알아듣지 못하는, 확장 전용 찾기 방법. */
        private val ODD = Regex(""":(?:-abp-|has-text|contains|upward|remove|style|matches-|xpath|nth-ancestor|watch-attr|min-text-length|others|if|if-not|shadow)\b|^\^|^\+js|^script:inject""")
        /** 엔진이 모르거나, 새 창이나 페이지 자체를 막는 규칙. 팝업은 엔소가 따로 막아요. */
        private val SKIP = setOf("popup", "popunder", "document", "doc", "all", "inline-script", "inline-font", "csp", "permissions", "removeparam", "queryprune", "replace", "uritransform", "urlskip", "header",
            "redirect", "redirect-rule", "rewrite", "generichide", "ghide", "specifichide", "shide", "elemhide", "ehide", "cookie", "app", "network", "jsonprune", "hls", "removeheader", "stealth", "extension", "content", "jsinject", "urlblock", "genericblock", "reason", "ipaddress", "method")
        /** 목록의 조건문에서 맞다고 볼 이름. */
        private val HERE = setOf("ext_ublock", "env_firefox", "env_mobile")

        /**
         * 목록이 커서(10만 줄 넘게) 통째로 들고 있지 않고 한 줄씩 읽어요.
         * @param net 엔진에 넘길 규칙을 읽는 대로 받아요.
         */
        fun read(texts: List<Sequence<String>>, net: (String) -> Unit): Filters {
            var count = 0; fun keep(rule: String) { count++; net(rule) }
            val wide = LinkedHashSet<String>(); val hosts = HashMap<String, MutableSet<String>>(); val but = HashMap<String, MutableSet<String>>()
            val all = HashSet<String>(); val quiet = LinkedHashSet<String>(); val none = LinkedHashSet<String>()
            for (text in texts) {
                val open = ArrayDeque<Boolean>()
                for (raw in text) {
                    val line = raw.trim()
                    if (line.startsWith("!#")) { when {
                        line.startsWith("!#if") -> open.addLast(holds(line.drop(4)))
                        line.startsWith("!#else") -> open.removeLastOrNull()?.let { open.addLast(!it) }
                        line.startsWith("!#endif") -> open.removeLastOrNull()
                    }; continue }
                    if (line.length < 4 || line[0] == '!' || line[0] == '[' || line.startsWith("# ") || false in open) continue
                    if (line[0] == '0' || line[0] == '1') HOSTS.find(line)?.let { keep("||${it.groupValues[1].lowercase()}^") }?.let { continue }
                    val cut = hide(line)
                    if (cut > 0) {
                        val at = cut / 8; val size = cut % 8; val sel = line.substring(at + size).trim()
                        val add = size == 2 && line[at] == '#'; val drop = size == 3 && line.startsWith("#@#", at)
                        if (!add && !drop || sel.isEmpty() || (':' in sel || sel[0] == '^' || sel[0] == '+' || sel[0] == 's') && ODD.containsMatchIn(sel) || '{' in sel || '\\' == sel.last()) continue
                        if (at == 0) { if (drop) all += sel else wide += sel; continue }
                        val on = line.substring(0, at).split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                        val here = on.filter { it[0] != '~' }; val off = on.filter { it[0] == '~' }.map { it.drop(1) }
                        if (drop) { here.forEach { but.getOrPut(it) { LinkedHashSet() } += sel }; continue }
                        if (here.isEmpty()) wide += sel else here.forEach { hosts.getOrPut(it) { LinkedHashSet() } += sel }
                        off.forEach { but.getOrPut(it) { LinkedHashSet() } += sel }
                        continue
                    }
                    val o = options(line)
                    if (o >= 0) {
                        val names = line.substring(o + 1).split(',').map { it.removePrefix("~").substringBefore('=') }
                        if (names.any { it in SKIP }) {
                            // 규칙이 화면을 망치는 사이트에서는 목록이 직접 숨기기를 꺼 둬요.
                            if (line.startsWith("@@||")) WHOLE.find(line.substring(0, o))?.groupValues?.get(1)?.let { h ->
                                if (names.any { it == "elemhide" || it == "ehide" || it == "document" || it == "doc" }) none += h.lowercase() else if (names.any { it == "generichide" || it == "ghide" }) quiet += h.lowercase()
                            }
                            continue
                        }
                    }
                    if (' ' in line && !line.startsWith("/")) continue
                    keep(line)
                }
            }
            wide -= all; hosts.values.forEach { it -= all }
            val shared = but.values.flatten().toSet(); val some = wide.filterTo(LinkedHashSet()) { it in shared }; wide -= some
            // 모든 사이트용에 이미 있는 것은 사이트마다 또 적지 않아요.
            hosts.values.forEach { it -= wide }
            return Filters(count, wide, some, hosts.filterValues { it.isNotEmpty() }, but, quiet, none)
        }

        /**
         * 자리를 지우는 규칙이면 표시(##, #@#, #?# 따위)가 있는 곳 × 8 + 표시의 길이, 아니면 0.
         * 십만 줄을 읽는 동안 줄마다 부르는 자리라 정규식을 쓰지 않아요.
         */
        private fun hide(line: String): Int {
            for (i in line.indices) when (line[i]) {
                '/', '|', '"', '!', ' ', '\t' -> return 0
                '#', '$' -> { var j = i + 1; while (j < line.length && j - i < 4 && line[j] in "@?$%") j++; return if (j < line.length && line[j] == line[i]) i * 8 + j - i + 1 else if (line[i] == '$' && j - i > 1 && line[j - 1] == '$') i * 8 + j - i else 0 }
            }
            return 0
        }
        /** 요청 규칙 끝에 붙은 조건이 시작하는 자리. 없으면 -1. */
        private fun options(line: String): Int { val i = line.lastIndexOf('$'); return if (i >= 0 && i + 1 < line.length && (line[i + 1].isLetterOrDigit() || line[i + 1] == '~') && !line.endsWith("/")) i else -1 }

        /** `(a && !b) || c` 같은 조건. */
        internal fun holds(text: String): Boolean {
            val words = Regex("""\(|\)|&&|\|\||!|\w+""").findAll(text).map { it.value }.toList(); var i = 0
            fun or(): Boolean {
                fun one(): Boolean = when (val w = words.getOrNull(i++)) { "!" -> !one(); "(" -> or().also { i++ }; else -> w in HERE }
                fun and(): Boolean { var v = one(); while (words.getOrNull(i) == "&&") { i++; val r = one(); v = v && r }; return v }
                var v = and(); while (words.getOrNull(i) == "||") { i++; val r = and(); v = v || r }; return v
            }
            return or()
        }
    }
}
