package com.timmnery.enso.ui

import com.timmnery.enso.L
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Browser
import com.timmnery.enso.Log
import com.timmnery.enso.MainActivity
import com.timmnery.enso.core.Texts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 파일 고르기나 폰 설정처럼 다른 앱을 불러요. 그 앱이 없는 폰에서도 엔소가 꺼지지 않아요. */
fun <I> ActivityResultLauncher<I>.call(what: I, b: Browser) = try { launch(what) } catch (e: ActivityNotFoundException) { Log.w(e); b.note(L("열 수 있는 앱이 없어요")) }

/** 폰에 있는 파일의 이름. */
fun MainActivity.nameOf(uri: Uri): String = runCatching { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: L("파일")

/** 여기서 볼 수 있는 파일이면 열고 true를 돌려줘요. PDF, 글, 저장한 웹페이지를 볼 수 있어요. 영상은 폰의 영상 앱에 맡겨요. */
fun MainActivity.look(uri: Uri, name: String, type: String?, outside: Boolean = false): Boolean {
    val end = name.substringAfterLast('.', "").lowercase(); val t = type.orEmpty()
    when {
        t == "application/pdf" || end == "pdf" -> { paper(uri, name, outside) }
        t == "text/html" || end in setOf("html", "htm") -> { ui.screens.clear(); core().scope.launch { val s = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull() }
            if (s == null) ui.browser.note(L("파일을 읽지 못했어요")) else ui.browser.glance("data:text/html;charset=utf-8;base64," + android.util.Base64.encodeToString(Texts.decode(s).toByteArray(), android.util.Base64.NO_WRAP), null) } }
        t.startsWith("text/") || end in setOf("txt", "log", "md", "csv", "json", "xml", "srt", "smi", "vtt", "ini") -> ui.show(Screen.Paper(uri, name))
        else -> return false
    }
    return true
}
private fun MainActivity.core() = ui.core

/** PDF를 화면 가득 열어요. 탭 목록에는 넣지 않아서 PC로 넘어가지 않아요. */
private fun MainActivity.paper(uri: Uri, name: String, outside: Boolean) { ui.sheet = null; ui.drawer = false; val from = ui.screens.lastOrNull()?.takeIf { !outside && it is Screen.Library }; ui.screens.clear(); ui.browser.glance(uri.toString(), null); ui.file = Opened(uri, name, outside, from) }
/** PDF를 닫고, 열기 전에 보던 곳으로 돌아가요. */
fun MainActivity.shut(f: Opened) { ui.browser.closeGlance(); ui.file = null; if (f.outside) moveTaskToBack(true) else f.from?.let(ui::show) }

/** 폰에 있는 PDF를 볼 때 맨 위에 나오는 막대. */
@Composable
fun FileBar(f: Opened, close: () -> Unit) {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalActivity.current; val shelf = ui.core.shelf
    Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Ic.back, L("뒤로"), ink.cardText, size = 20.dp, onClick = close)
        Label(f.name, ink.cardText, Modifier.weight(1f).padding(horizontal = 4.dp), size = 15.sp, weight = FontWeight.Medium)
        IconButton(Ic.search, L("PDF에서 찾기"), ink.cardText, size = 20.dp) { ui.sheet = Sheet.Find }
        IconButton(Ic.more, L("더 보기"), ink.cardText, size = 20.dp) { ui.sheet = Sheet.Pick(f.name, listOfNotNull(
            Choice(L("공유"), Ic.share) { runCatching { activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, f.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }.onFailure { Log.w(it) } },
            Choice(L("다른 앱으로 열기"), Ic.out) { activity.elsewhere(f.uri.toString(), "application/pdf") },
            // 엔소가 받은 파일은 이미 다운로드 폴더에 있어요.
            if (f.uri.authority?.startsWith(activity.packageName) == true) null else Choice(L("폰에 저장"), Ic.download) { ui.core.scope.launch {
                val name = shelf.clean(f.name).let { if (it.endsWith(".pdf", true)) it else "$it.pdf" }
                runCatching { shelf.save(name, "application/pdf", f.uri.toString(), false) { o -> activity.contentResolver.openInputStream(f.uri)!!.use { it.copyTo(o) } } }.onSuccess { ui.browser.note(L("{0} 저장했어요", name)) }.onFailure { Log.w(it); ui.browser.note(L("저장하지 못했어요")) }
            } })) }
    }
}

/** 글 파일 읽기. 예전 한글 방식으로 저장된 파일도 깨지지 않게 읽어요. */
@Composable
fun PaperScreen(s: Screen.Paper) {
    val ui = LocalUi.current; val ink = LocalInk.current; val activity = LocalActivity.current
    val lines by produceState<List<String>?>(null, s) { value = withContext(Dispatchers.IO) { runCatching { activity.contentResolver.openInputStream(s.uri)!!.use { it.readNBytesOr(12_000_000) } }.map { Texts.decode(it).lines().chunked(24) { l -> l.joinToString("\n") } }.getOrElse { Log.w(it); listOf(L("파일을 읽지 못했어요")) } } }
    val size = LocalMine.current.text.let { if (it == 0) 100 else it }
    Frame(s.name, trailing = { IconButton(Ic.size, L("글자 크기"), ink.cardText, size = 20.dp) { ui.sheet = Sheet.Size } }) {
        SelectionContainer { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) { items(lines.orEmpty()) { BasicText(it, style = TextStyle(ink.cardText, (16 * size / 100).sp, lineHeight = (27 * size / 100).sp)) } } }
    }
}
private fun java.io.InputStream.readNBytesOr(max: Int): ByteArray { val out = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); while (out.size() < max) { val n = read(b); if (n < 0) break; out.write(b, 0, n) }; return out.toByteArray() }
