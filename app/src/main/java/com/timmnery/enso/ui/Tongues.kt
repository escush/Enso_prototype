package com.timmnery.enso.ui

import com.timmnery.enso.L
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Mine
import mozilla.components.concept.engine.translate.ModelState

/** 번역 설정: 어떤 언어를 저절로 번역할지, 어떤 언어의 자료를 미리 받아 둘지. */
@Composable
fun TonguesScreen() {
    val ui = LocalUi.current; val b = ui.browser; val ink = LocalInk.current; val local by b.local.collectAsState(); val m = local.mine; val t = ui.core.tongue
    val all = watch { it.translationEngine.supportedLanguages }; val models = watch { it.translationEngine.languageModels }; val mother = ui.mother()
    LaunchedEffect(Unit) { t.look() }
    fun set(change: (Mine) -> Mine) = b.set { it.copy(mine = change(it.mine)) }
    fun choose(title: String, have: Set<String>, pick: (String) -> Unit) {
        val list = all?.fromLanguages.orEmpty().map { it.code.substringBefore('-') }.distinct().filter { it != mother && it !in have }.map { it to (tongue(it) ?: it) }.sortedBy { it.second }
        if (list.isEmpty()) b.note(L("언어 목록을 아직 받지 못했어요")) else ui.sheet = Sheet.Pick(title, list.map { (c, n) -> Choice(n) { pick(c) } })
    }
    Frame(L("번역할 언어")) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Item(L("어떤 언어로 읽을까요"), L("번역은 폰 안에서 하고, 페이지의 글을 밖으로 보내지 않아요"), Ic.translate, onClick = {
                val to = all?.toLanguages.orEmpty().map { it.code to (tongue(it.code) ?: it.code) }.sortedBy { it.second }
                if (to.isEmpty()) b.note(L("언어 목록을 아직 받지 못했어요")) else ui.sheet = Sheet.Pick(L("어떤 언어로 읽을까요"), to.map { (c, n) -> Choice(n, on = c == mother) { set { it.copy(lang = c) } } })
            }) { Label(tongue(mother) ?: mother, ink.cardFaint, size = 14.sp) } }
            item { Head(L("저절로 번역할 언어")) }
            items(m.always.sorted(), key = { "a$it" }) { c -> Item(tongue(c) ?: c) { IconButton(Ic.close, L("빼기"), ink.cardFaint, box = 40.dp, size = 15.dp) { set { it.copy(always = it.always - c) } } } }
            item { Item(L("언어 추가"), if (m.always.isEmpty()) L("추가한 언어의 페이지는 열자마자 번역돼요") else null, Ic.plus, onClick = { choose(L("저절로 번역할 언어"), m.always) { c -> set { it.copy(always = it.always + c, never = it.never - c) } } }) }
            item { Head(L("번역을 권하지 않을 언어")) }
            items(m.never.sorted(), key = { "n$it" }) { c -> Item(tongue(c) ?: c) { IconButton(Ic.close, L("빼기"), ink.cardFaint, box = 40.dp, size = 15.dp) { set { it.copy(never = it.never - c) } } } }
            item { Item(L("언어 추가"), if (m.never.isEmpty()) L("원래 읽을 수 있는 언어를 넣어 두세요") else null, Ic.plus, onClick = { choose(L("번역을 권하지 않을 언어"), m.never) { c -> set { it.copy(never = it.never + c, always = it.always - c) } } }) }
            if (m.still.isNotEmpty()) item { Head(L("번역하지 않을 사이트")) }
            items(m.still.sorted(), key = { "s$it" }) { h -> Item(h, lead = { Favicon("https://$h", null, null, 20.dp) }) { IconButton(Ic.close, L("빼기"), ink.cardFaint, box = 40.dp, size = 15.dp) { set { it.copy(still = it.still - h) } } } }
            item { Head(L("인터넷 없이 번역하기")) }
            val list = models.orEmpty().filter { it.language?.code != null }.map { it to (tongue(it.language!!.code) ?: it.language!!.code) }.sortedWith(compareBy({ it.first.status != ModelState.DOWNLOADED }, { it.second }))
            if (list.isEmpty()) item { Empty(L("언어 목록을 받는 중이에요")) }
            items(list, key = { "m" + it.first.language!!.code }) { (x, name) ->
                val code = x.language!!.code; val busy = x.status == ModelState.DOWNLOAD_IN_PROGRESS || x.status == ModelState.DELETION_IN_PROGRESS
                Item(name, when (x.status) { ModelState.DOWNLOADED -> L("받아 뒀어요"); ModelState.DOWNLOAD_IN_PROGRESS -> L("받는 중이에요"); ModelState.DELETION_IN_PROGRESS -> L("지우는 중이에요"); ModelState.ERROR_DOWNLOAD -> L("받지 못했어요"); else -> null } ?: x.size?.takeIf { it > 0 }?.let { ui.core.sizes.formatSizeInBytes(it) }) {
                    if (!busy) { if (x.status == ModelState.DOWNLOADED || x.status == ModelState.ERROR_DELETION) IconButton(Ic.trash, L("삭제"), ink.cardFaint, box = 40.dp, size = 18.dp) { t.model(code, false) } else IconButton(Ic.download, L("받기"), ink.cardText, box = 40.dp, size = 19.dp) { t.model(code, true) } }
                }
            }
        }
    }
}
