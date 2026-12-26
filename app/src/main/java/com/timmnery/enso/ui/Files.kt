package com.timmnery.enso.ui

import com.timmnery.enso.L
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.timmnery.enso.MainActivity
import com.timmnery.enso.short
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status

@Composable
fun files(): List<DownloadState> = watch { s -> s.downloads.values.filter { !it.private && it.status != Status.CANCELLED }.sortedByDescending { it.createdTime } }

private val KINDS = listOf("" to L("전체"), "photo" to L("사진"), "film" to L("동영상"), "sound" to L("소리"), "paper" to L("문서"), "rest" to L("그 밖"))
private val PAPER = setOf("pdf", "txt", "hwp", "hwpx", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "html", "htm", "md", "epub", "rtf")
fun DownloadState.kind(): String { val t = contentType.orEmpty(); val end = fileName.orEmpty().substringAfterLast('.', "").lowercase(); return when { t.startsWith("image/") -> "photo"; t.startsWith("video/") -> "film"; t.startsWith("audio/") -> "sound"; end in PAPER || t.startsWith("text/") -> "paper"; else -> "rest" } }
private fun DownloadState.glyph() = when (kind()) { "photo" -> Ic.image; "film" -> Ic.film; "sound" -> Ic.sound; "paper" -> Ic.text; else -> Ic.file }

fun MainActivity.send(d: DownloadState) {
    val uri = core().downloadFiles.findShareableDownloadFileUri(d.fileName, d.directoryPath) ?: return core().browser.note(L("파일이 지워졌거나 옮겨졌어요"))
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(d.contentType ?: "application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}
private fun MainActivity.core() = ui.core

/** 받은 파일과 받는 중인 파일. */
@Composable
fun Downloads() {
    val ui = LocalUi.current; val ink = LocalInk.current; val core = ui.core; val loads = core.loads; val b = ui.browser; val activity = LocalActivity.current; val scope = rememberCoroutineScope()
    val all = files(); val works by core.shelf.works.collectAsState(); val local by b.local.collectAsState()
    var kind by remember { mutableStateOf("") }; var sort by remember { mutableIntStateOf(0) }; var q by remember { mutableStateOf(TextFieldValue()) }
    val some = all.filter { (kind.isEmpty() || it.kind() == kind) && (q.text.isBlank() || it.fileName.orEmpty().contains(q.text.trim(), true)) }.let { l -> when (sort) { 1 -> l.sortedBy { it.fileName.orEmpty().lowercase() }; 2 -> l.sortedByDescending { it.contentLength ?: 0 }; else -> l } }
    fun more(d: DownloadState) { ui.sheet = Sheet.Pick(d.fileName ?: L("파일"), buildList {
        if (d.status == Status.COMPLETED) { add(Choice(L("다른 앱으로 열기"), Ic.out) { activity.open(d, elsewhere = true) }); add(Choice(L("공유"), Ic.share) { activity.send(d) })
            add(Choice(L("이름 바꾸기"), Ic.edit) { ui.sheet = Sheet.Ask(L("이름 바꾸기"), d.fileName.orEmpty(), L("파일 이름")) { t -> scope.launch { loads.rename(d, t) } } }) }
        if (d.url.startsWith("http")) add(Choice(L("주소 복사"), Ic.copy) { copy(ui, d.url) })
        add(Choice(L("목록에서만 지우기"), Ic.close) { core.downloads.removeDownload(d.id, false) })
        add(Choice(L("파일까지 지우기"), Ic.trash) { core.downloads.removeDownload(d.id, true) })
    }) }
    if (all.isNotEmpty()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(q, { q = it }, L("파일 이름으로 찾기"), Modifier.weight(1f))
            IconButton(Ic.sort, L("정렬"), ink.cardFaint, size = 20.dp) { ui.sheet = Sheet.Pick(L("정렬"), listOf(L("최근에 받은 순서"), L("이름 순서"), L("큰 파일 먼저")).mapIndexed { i, n -> Choice(n, on = i == sort) { sort = i } }) }
        }
        val there = all.map { it.kind() }.toSet()
        if (there.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Chips(KINDS.filter { it.first.isEmpty() || it.first in there }, kind) { kind = it } }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Item(L("폰에 있는 파일 열기"), L("PDF와 텍스트를 볼 수 있어요"), Ic.folder, onClick = { activity.pick() }); Gap() }
        items(works) { w -> Item(w.name, L("받는 중 {0}%", (w.part * 100).toInt()), Ic.film) { IconButton(Ic.close, L("그만 받기"), ink.cardFaint, box = 40.dp, size = 15.dp) { w.job.cancel() } }; Part(w.part) }
        items(local.waiting) { w -> Item(w.name ?: w.url.short(), L("와이파이를 기다리고 있어요"), Ic.clock, onClick = { loads.now(w) }) { IconButton(Ic.download, L("지금 받기"), ink.cardText, box = 40.dp, size = 19.dp) { loads.now(w) }; IconButton(Ic.close, L("받지 않기"), ink.cardFaint, box = 40.dp, size = 15.dp) { loads.forget(w) } } }
        if (some.isEmpty() && works.isEmpty() && local.waiting.isEmpty()) item { Empty(if (all.isEmpty()) L("받은 파일이 없어요") else L("찾는 파일이 없어요")) }
        items(some, key = { it.id }) { d ->
            val live = d.status == Status.DOWNLOADING || d.status == Status.INITIATED; val size = d.contentLength?.takeIf { it > 0 }; val part = size?.let { d.currentBytesCopied.toFloat() / it }
            fun big(n: Long) = core.sizes.formatSizeInBytes(n)
            val state = when (d.status) {
                Status.COMPLETED -> listOfNotNull(size?.let(::big), day(d.createdTime)).joinToString(" · ")
                Status.FAILED -> L("받지 못했어요")
                else -> (if (d.status == Status.PAUSED) L("멈춤 · ") else "") + big(d.currentBytesCopied) + (size?.let { " / ${big(it)}" } ?: "")
            }
            Column {
                Item(d.fileName ?: d.url.short(), state, d.glyph(), onClick = { when (d.status) { Status.COMPLETED -> activity.open(d); Status.PAUSED, Status.FAILED -> loads.again(d); else -> loads.pause(d) } }) {
                    if (live) IconButton(Ic.pause, L("잠시 멈춤"), ink.cardText, box = 40.dp, size = 19.dp) { loads.pause(d) }
                    if (d.status == Status.PAUSED) IconButton(Ic.play, L("이어 받기"), ink.cardText, box = 40.dp, size = 19.dp) { loads.again(d) }
                    if (d.status == Status.FAILED) IconButton(Ic.reload, L("다시 받기"), ink.cardText, box = 40.dp, size = 19.dp) { loads.again(d) }
                    if (d.status == Status.COMPLETED || d.status == Status.FAILED) IconButton(Ic.more, L("파일 메뉴"), ink.cardFaint, box = 40.dp, size = 18.dp) { more(d) }
                    else IconButton(Ic.close, L("그만 받기"), ink.cardFaint, box = 40.dp, size = 15.dp) { loads.cancel(d) }
                }
                if (d.status != Status.COMPLETED && d.status != Status.FAILED && part != null) Part(part)
            }
        }
        item { Gap(); FolderRow(local.mine.folder) }
        if (all.isNotEmpty() || local.waiting.isNotEmpty()) item { Item(L("와이파이에서만 받기"), L("모바일 데이터일 때는 기다렸다가 받아요")) { Switch(local.mine.wifi) { on -> b.set { it.copy(mine = it.mine.copy(wifi = on)) } } }
            Item(L("받기 전에 확인"), L("이름을 보여주고 물어본 뒤에 받아요")) { Switch(local.mine.ask) { on -> b.set { it.copy(mine = it.mine.copy(ask = on)) } } } }
    }
}

/** 받을 폴더 고르기. */
@Composable
fun FolderRow(now: String) {
    val ui = LocalUi.current; val activity = LocalActivity.current
    val good = remember(now, ui.covered) { now.isEmpty() || ui.core.downloadFiles.chosen() != null }
    Item(L("받을 폴더"), if (now.isEmpty()) L("폰의 다운로드 폴더") else if (good) com.timmnery.enso.Files.name(now) else L("고른 폴더를 찾을 수 없어서 폰의 다운로드 폴더에 받아요"), onClick = {
        ui.sheet = Sheet.Pick(L("받을 폴더"), listOf(Choice(L("폰의 다운로드 폴더"), Ic.download, on = now.isEmpty()) { activity.keep(null) }, Choice(if (now.isEmpty()) L("다른 폴더 고르기") else com.timmnery.enso.Files.name(now), Ic.folder, on = now.isNotEmpty()) { activity.folder() }))
    })
}

@Composable
private fun Part(part: Float) {
    val ink = LocalInk.current
    Box(Modifier.fillMaxWidth().padding(start = 57.dp, end = 24.dp, bottom = 6.dp).height(3.dp).background(ink.cardText.copy(alpha = .1f), CircleShape)) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(ink.accentOnCard, CircleShape)) }
}

/** 파일을 받기 전에 이름을 보여주고 물어봐요. */
@Composable
fun ColumnScope.DownloadCard(s: Sheet.Download) {
    val ui = LocalUi.current; val local by ui.browser.local.collectAsState(); val metered by ui.core.loads.metered.collectAsState()
    var name by remember(s) { mutableStateOf(TextFieldValue(s.name, TextRange(0, s.name.substringBeforeLast('.').length))) }
    val cell = metered && local.mine.wifi && s.later != null
    fun named() = ui.core.shelf.clean(name.text).let { com.timmnery.enso.core.Names.keep(s.name, it) }
    val view = s.view?.takeIf { !cell }
    CardTitle(if (s.again) L("이미 받은 파일이에요") else L("파일 받기"), listOfNotNull(s.size, if (cell) L("지금은 모바일 데이터예요") else null).joinToString(" · ").ifEmpty { null })
    Field(name, { name = it }, L("파일 이름"), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    when {
        s.again -> Buttons(L("열기"), L("다시 받기"), no = { ui.sheet = null; s.no(); s.open() }) { ui.sheet = null; s.ok(named()) }
        // PDF는 받자마자 여기서 볼 수 있어요.
        view != null -> Buttons(L("받기만 하기"), L("받아서 보기"), no = { ui.sheet = null; s.ok(named()) }) { ui.sheet = null; view(named()) }
        cell -> Buttons(L("지금 받기"), L("와이파이에서 받기"), no = { ui.sheet = null; s.ok(named()) }) { ui.sheet = null; s.no(); s.later(named()) }
        else -> Buttons(L("취소"), L("받기"), no = { ui.sheet = null; s.no() }) { ui.sheet = null; s.ok(named()) }
    }
}
