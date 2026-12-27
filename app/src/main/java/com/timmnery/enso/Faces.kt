package com.timmnery.enso

import android.net.Uri
import com.timmnery.enso.core.Texts
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.ExperimentalAndroidComponentsApi
import mozilla.components.concept.engine.preferences.Branch

/** 내 글꼴로 웹페이지 읽기. 글꼴 파일은 앱 안에만 복사해 둬요. */
class Faces(private val core: Core) {
    private val dir get() = File(core.app.filesDir, "fonts").apply { mkdirs() }
    fun all(): List<String> = dir.listFiles().orEmpty().mapNotNull { it.nameWithoutExtension.takeIf(String::isNotBlank) }.sorted()

    /** 새 글꼴의 이름. 글꼴 파일이 아니면 null이에요. */
    suspend fun add(uri: Uri): String? = withContext(Dispatchers.IO) {
        val b = core.app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        val name = Texts.face(b)?.replace('/', ' ') ?: return@withContext null
        File(dir, "$name.ttf").writeBytes(b); name
    }
    fun drop(name: String) { File(dir, "$name.ttf").delete(); profile()?.let { File(it, "fonts/$name.ttf").delete() } }
    private fun profile() = File(core.app.filesDir, "mozilla").listFiles()?.firstOrNull { it.isDirectory && it.name.endsWith(".default") }

    /** 엔진은 켜질 때 자기 폴더의 글꼴을 읽어요. 그래서 엔진보다 먼저 옮겨 둬요. */
    fun ready() { runCatching { known = all().toSet()
        val to = File(profile() ?: return, "fonts"); if (dir.listFiles().isNullOrEmpty()) return; to.mkdirs(); dir.listFiles()!!.forEach { f -> File(to, f.name).let { if (!it.exists() || it.length() != f.length()) f.copyTo(it, true) } } }.onFailure { Log.w(it) } }

    private var known = emptySet<String>()
    /** 엔진이 켜진 다음에 넣은 글꼴이라서, 엔소를 다시 켜야 보이면 true. */
    fun late(name: String) = name.isNotEmpty() && !name.startsWith("@") && name !in known
    /** 폰에 든 명조: 한글과 한자, 나머지. 없는 폰도 있어요. */
    val serif: Pair<String, String>? by lazy { val has = File("/system/fonts").list().orEmpty(); if (has.any { it.startsWith("NotoSerifCJK") }) "Noto Serif CJK KR" to "Noto Serif" else null }

    /** 고른 글꼴을 모든 페이지에 써요. 아이콘 글꼴은 그대로 둬요. */
    @OptIn(ExperimentalAndroidComponentsApi::class)
    fun start() {
        core.scope.launch { core.local.map { it.mine.face }.distinctUntilChanged().collect { name ->
            for (kind in listOf("sans-serif", "serif")) for (lang in listOf("ko", "x-western", "x-unicode", "ja", "zh-CN")) set("font.name.$kind.$lang", when { name.isEmpty() || name == "@sans" -> null; name == "@serif" -> serif?.let { if (lang.startsWith("x-")) it.second else it.first }; else -> name })
            if (name.isEmpty()) core.engine.clearBrowserUserPref("browser.display.use_document_fonts", {}, {}) else core.engine.setBrowserPref("browser.display.use_document_fonts", 0, Branch.USER, {}, { Log.w(it) })
        } }
    }
    @OptIn(ExperimentalAndroidComponentsApi::class)
    private fun set(pref: String, value: String?) = if (value == null) core.engine.clearBrowserUserPref(pref, {}, {}) else core.engine.setBrowserPref(pref, value, Branch.USER, {}, { Log.w(it) })
}
