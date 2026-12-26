package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.core.Node
import com.timmnery.enso.core.Rec

private val CELL = 88.dp

/**
 * 새 탭 화면. 에센셜과 지금 스페이스에 고정한 탭을 아이콘으로 모아 보여줘요. 탭 목록과 같은 것이라, PC 젠에서 고정한 사이트도 그대로 나와요.
 *
 * @param docked 사이드바가 늘 보이는 넓은 화면이면 true. 그때는 하단 바가 없어서 검색 칸도 함께 보여줘요. @param bar 하단 바의 높이.
 */
@Composable
fun Start(space: Rec, docked: Boolean, bar: Dp) {
    val ui = LocalUi.current; val ink = LocalInk.current; val lib = library()
    val all = remember(lib, space.id) { lib.essentials(space.id).map { Node.Tab(it) } + lib.pinned(space.id) }
    Column(Modifier.fillMaxSize().padding(bottom = bar), Arrangement.Center, Alignment.CenterHorizontally) {
        if (docked) { Title(space.str("name").orEmpty()); Spacer(Modifier.height(24.dp)) }
        if (all.isEmpty()) {
            Icon(Ic.pin, ink.faint, 30.dp); Spacer(Modifier.height(14.dp))
            Label(L("고정한 사이트가 여기에 모여요"), ink.text, weight = FontWeight.Medium); Spacer(Modifier.height(6.dp))
            Label(L("탭 목록에서 탭을 길게 눌러 고정해 보세요"), ink.faint, Modifier.padding(horizontal = 28.dp), size = 13.sp, lines = 2, align = TextAlign.Center)
        } else BoxWithConstraints(Modifier.weight(1f, fill = !docked), Alignment.Center) {
            val most = ((maxWidth - 16.dp) / CELL).toInt().coerceIn(3, 6); val across = most.coerceAtMost(all.size)
            LazyVerticalGrid(GridCells.Fixed(across), Modifier.width(minOf(CELL * across, maxWidth - 16.dp)), contentPadding = PaddingValues(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(all, key = { it.id }) { Pinned(it) }
            }
        }
    }
}

/** 고정한 사이트나 폴더 하나. 누르면 그 탭으로 가고, 길게 누르면 탭 목록과 같은 메뉴가 나와요. */
@Composable
private fun Pinned(n: Node) {
    val ui = LocalUi.current; val ink = LocalInk.current; val b = ui.browser
    fun go(id: String) { b.select(id); ui.picked() }
    val name = when (n) { is Node.Tab -> b.title(n.rec); is Node.Folder -> n.rec.str("name").orEmpty(); is Node.Split -> n.tabs.joinToString(" · ") { b.title(it) } }
    Column(
        Modifier.fillMaxWidth().clip(round(16)).hold(n.id, name, ink.text, {
            when (n) { is Node.Tab -> go(n.id); is Node.Folder -> ui.open(n); is Node.Split -> n.tabs.firstOrNull()?.let { go(it.id) } }
        }, { ui.sheet = when (n) { is Node.Tab -> Sheet.TabMenu(n.id); is Node.Folder -> Sheet.FolderMenu(n.id); is Node.Split -> n.tabs.firstOrNull()?.let { Sheet.TabMenu(it.id) } } }).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(58.dp).background(ink.lifted, round(17)), Alignment.Center) {
            when (n) {
                is Node.Tab -> RecIcon(n.rec, 28.dp)
                is Node.Split -> Few(n.tabs.take(4))
                is Node.Folder -> { val inside = b.tabsIn(n).take(4); if (inside.isEmpty()) SpaceIcon(n.rec.str("icon"), ink.text, 26.dp, if (ui.core.feeds.isLive(n.rec)) Ic.rss else Ic.folder) else Few(inside) }
            }
        }
        Spacer(Modifier.height(7.dp))
        Label(name, ink.text.copy(alpha = ink.text.alpha * .86f), Modifier.padding(horizontal = 4.dp), size = 12.sp, align = TextAlign.Center)
    }
}

/** 폴더 안의 사이트 몇 개를 작게 모아 보여줘요. */
@Composable
private fun Few(all: List<Rec>) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    all.chunked(2).forEach { two -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { two.forEach { RecIcon(it, 17.dp) } } }
}

/** 폴더에 든 것을 카드로 펼쳐요. */
private fun Ui.open(f: Node.Folder) {
    val b = browser
    val news = b.local.value.feeds[f.id]?.items.orEmpty().map { i -> Choice(i.title, Ic.rss) { b.open(i.url); picked() } }
    val tabs = f.children.flatMap { n -> when (n) { is Node.Folder -> listOf(n); is Node.Split -> n.tabs.map { Node.Tab(it) }; is Node.Tab -> listOf(n) } }.map { n ->
        if (n is Node.Folder) Choice(n.rec.str("name").orEmpty(), rec = n.rec) { open(n) } else Choice(b.title((n as Node.Tab).rec), rec = n.rec) { b.select(n.id); picked() }
    }
    if (news.isEmpty() && tabs.isEmpty()) b.note(L("빈 폴더예요")) else sheet = Sheet.Pick(f.rec.str("name").orEmpty(), news + tabs)
}
