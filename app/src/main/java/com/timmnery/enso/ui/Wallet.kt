package com.timmnery.enso.ui

import com.timmnery.enso.L
import com.timmnery.enso.Lang
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timmnery.enso.Wallet
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import mozilla.components.concept.storage.Address
import mozilla.components.concept.storage.CreditCard
import mozilla.components.concept.storage.UpdatableAddressFields

/** 카드 회사 이름. */
fun brand(type: String) = when (type) {
    "visa" -> "Visa"; "mastercard" -> "Mastercard"; "amex" -> "American Express"; "jcb" -> "JCB"; "unionpay" -> "UnionPay"; "diners" -> "Diners Club"; "discover" -> "Discover"
    else -> L("카드")
}

@Composable
fun CardsScreen() {
    val ui = LocalUi.current; val wallet = ui.core.wallet; val ink = LocalInk.current
    var all by remember { mutableStateOf<List<CreditCard>?>(null) }
    LaunchedEffect(ui.screens.size) { all = runCatching { wallet.cards() }.getOrDefault(emptyList()) }
    Frame(L("저장한 카드"), { IconButton(Ic.plus, L("카드 추가"), ink.cardText) { ui.show2(Screen.Card(null)) } }) {
        val list = all ?: return@Frame
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isEmpty()) item { Empty(L("아직 저장한 카드가 없어요.\n위의 + 버튼으로 추가할 수 있어요.")) }
            items(list, key = { it.guid }) { c -> Item(brand(c.cardType) + " ···· " + c.cardNumberLast4, listOf("%02d/%02d".format(c.expiryMonth, c.expiryYear % 100), c.billingName).filter { it.isNotBlank() }.joinToString(" · "), Ic.card, onClick = { ui.show2(Screen.Card(c.guid)) }) }
        }
    }
}

/** 이름표가 붙은 입력 칸. */
@Composable
private fun Line(name: String, value: TextFieldValue, hint: String = "", type: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier, change: (TextFieldValue) -> Unit) {
    Column(modifier.padding(bottom = 14.dp)) {
        Label(name, LocalInk.current.cardFaint, Modifier.padding(start = 4.dp, bottom = 6.dp), size = 13.sp)
        Field(value, change, hint, keyboard = KeyboardOptions(keyboardType = type))
    }
}

private fun end(s: String) = TextFieldValue(s, TextRange(s.length))
private fun nation(code: String) = runCatching { Locale.Builder().setRegion(code).build().getDisplayCountry(Lang.locale) }.getOrDefault(code)

@Composable
fun CardScreen(id: String?) {
    val ui = LocalUi.current; val wallet = ui.core.wallet; val b = ui.browser; val scope = rememberCoroutineScope(); val activity = LocalActivity.current
    var number by remember(id) { mutableStateOf(TextFieldValue("")) }; var date by remember(id) { mutableStateOf(TextFieldValue("")) }; var name by remember(id) { mutableStateOf(TextFieldValue("")) }
    var ready by remember(id) { mutableStateOf(id == null) }
    fun four(d: String) = if (d.length == 15) listOf(d.take(4), d.substring(4, 10), d.drop(10)).joinToString(" ") else d.chunked(4).joinToString(" ")
    LaunchedEffect(id) { if (id != null) { runCatching { wallet.card(id) }.getOrNull()?.let { c -> number = end(four(c.cardNumber)); date = end("%02d/%02d".format(c.expiryMonth, c.expiryYear % 100)); name = end(c.billingName) }; ready = true } }
    // 카드 번호가 보이는 동안에는 화면 캡처와 최근 앱 미리 보기를 막아요.
    DisposableEffect(Unit) { activity.hide(true); onDispose { activity.hide(false) } }
    fun save() {
        val d = Wallet.digits(number.text); val e = Wallet.digits(date.text); val month = e.take(2).toIntOrNull() ?: 0; val year = 2000 + (e.drop(2).toIntOrNull() ?: 0); val now = LocalDate.now()
        when {
            !Wallet.valid(d) -> b.note(L("카드 번호를 다시 확인해 주세요"))
            e.length != 4 || month !in 1..12 -> b.note(L("유효 기간을 월/년 네 자리로 넣어 주세요"))
            year * 12 + month < now.year * 12 + now.monthValue -> b.note(L("유효 기간이 지난 카드예요"))
            else -> scope.launch { runCatching { wallet.save(id, d, month, year, name.text.trim()) }.onSuccess { ui.screens.removeLastOrNull(); b.note(L("카드를 저장했어요")) }.onFailure { b.note(L("저장하지 못했어요")) } }
        }
    }
    Frame(if (id == null) L("카드 추가") else L("카드")) {
        if (!ready) return@Frame
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp)) {
            Line(L("카드 번호"), number, "0000 0000 0000 0000", KeyboardType.Number) { t -> val d = Wallet.digits(t.text).take(19); number = if (d == Wallet.digits(number.text)) t else end(four(d)) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Line(L("유효 기간"), date, L("월/년"), KeyboardType.Number, Modifier.weight(1f)) { t -> val d = Wallet.digits(t.text).take(4); date = if (d == Wallet.digits(date.text)) t else end(if (d.length > 2) d.take(2) + "/" + d.drop(2) else d) }
                Line(L("카드에 적힌 이름"), name, if (Lang.en) "JANE DOE" else "HONG GILDONG", modifier = Modifier.weight(1.6f)) { name = it }
            }
            Label(L("보안 코드(CVC)는 저장하지 않아요. 결제할 때 직접 넣어 주세요."), LocalInk.current.cardFaint, Modifier.padding(start = 4.dp, bottom = 18.dp), size = 13.sp, lines = 3)
            Ends(id != null, L("이 카드를 지울까요?"), { wallet.dropCard(id!!) }, ::save)
        }
    }
}

@Composable
private fun Ends(old: Boolean, ask: String, drop: suspend () -> Unit, save: () -> Unit) {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        if (old) Button(L("삭제"), Modifier.weight(1f), strong = false) { ui.sheet = Sheet.Confirm(ask, L("PC와 동기화하고 있으면 PC에서도 지워져요"), L("삭제")) { ui.core.scope.launch { drop(); ui.screens.removeLastOrNull() } } }
        Button(L("저장"), Modifier.weight(1f), onClick = save)
    }
}

// ---- 주소 ----

@Composable
fun PlacesScreen() {
    val ui = LocalUi.current; val wallet = ui.core.wallet; val ink = LocalInk.current
    var all by remember { mutableStateOf<List<Address>?>(null) }
    LaunchedEffect(ui.screens.size) { all = runCatching { wallet.addresses() }.getOrDefault(emptyList()) }
    Frame(L("저장한 주소"), { IconButton(Ic.plus, L("주소 추가"), ink.cardText) { ui.show2(Screen.Place(null)) } }) {
        val list = all ?: return@Frame
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isEmpty()) item { Empty(L("아직 저장한 주소가 없어요.\n위의 + 버튼으로 추가할 수 있어요.")) }
            items(list, key = { it.guid }) { a -> Item(a.name.ifBlank { L("이름 없음") }, listOf(a.streetAddress.lines().joinToString(" "), Wallet.phone(a.tel)).filter { it.isNotBlank() }.joinToString("\n"), Ic.house, onClick = { ui.show2(Screen.Place(a.guid)) }) }
        }
    }
}

@Composable
fun PlaceScreen(id: String?) {
    val ui = LocalUi.current; val wallet = ui.core.wallet; val b = ui.browser; val scope = rememberCoroutineScope(); val ink = LocalInk.current
    @Composable fun cell() = remember(id) { mutableStateOf(TextFieldValue("")) }
    var name by cell(); var tel by cell(); var zip by cell(); var one by cell(); var two by cell(); var mail by cell(); var city by cell(); var state by cell()
    var land by remember(id) { mutableStateOf(Lang.phone.country.ifEmpty { "KR" }) }; var before by remember(id) { mutableStateOf<Address?>(null) }; var ready by remember(id) { mutableStateOf(id == null) }
    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        runCatching { wallet.address(id) }.getOrNull()?.let { a ->
            val lines = a.streetAddress.lines(); before = a; land = a.country.ifEmpty { "KR" }; name = end(a.name); tel = end(Wallet.phone(a.tel)); zip = end(a.postalCode)
            one = end(lines.first()); two = end(lines.drop(1).joinToString(" ")); mail = end(a.email); city = end(a.addressLevel2); state = end(a.addressLevel1)
        }
        ready = true
    }
    fun save() {
        if (name.text.isBlank() && one.text.isBlank()) { b.note(L("이름이나 주소를 넣어 주세요")); return }
        val street = listOf(one.text.trim(), two.text.trim()).filter { it.isNotEmpty() }.joinToString("\n"); val korea = land == "KR"; val area = Wallet.region(one.text)
        val a = UpdatableAddressFields(name = name.text.trim(), organization = before?.organization.orEmpty(), streetAddress = street, addressLevel3 = before?.addressLevel3.orEmpty(),
            addressLevel2 = if (korea) area.second else city.text.trim(), addressLevel1 = if (korea) area.first else state.text.trim(),
            postalCode = zip.text.trim(), country = land, tel = Wallet.plus(tel.text, land), email = mail.text.trim())
        scope.launch { runCatching { wallet.save(id, a) }.onSuccess { ui.screens.removeLastOrNull(); b.note(L("주소를 저장했어요")) }.onFailure { b.note(L("저장하지 못했어요")) } }
    }
    Frame(if (id == null) L("주소 추가") else L("주소")) {
        if (!ready) return@Frame
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Line(L("이름"), name, L("홍길동")) { name = it }
                Line(L("전화번호"), tel, if (land == "KR") "010-1234-5678" else "", KeyboardType.Phone) { tel = it }
                Line(L("우편번호"), zip, if (land == "KR") "06133" else "", if (land == "KR") KeyboardType.Number else KeyboardType.Text) { zip = it }
                Line(L("주소"), one, L("서울특별시 강남구 테헤란로 123")) { one = it }
                Line(L("상세 주소"), two, L("4층 401호")) { two = it }
                if (land != "KR") Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Line(L("도시"), city, modifier = Modifier.weight(1f)) { city = it }; Line(L("시·도"), state, modifier = Modifier.weight(1f)) { state = it } }
                Line(L("이메일"), mail, if (Lang.en) "jane@example.com" else "hong@example.com", KeyboardType.Email) { mail = it }
            }
            Item(L("나라"), onClick = {
                val all = Locale.getISOCountries().map { it to nation(it) }.sortedBy { it.second }
                ui.sheet = Sheet.Pick(L("나라"), (listOf("KR", "US", "JP").mapNotNull { k -> all.firstOrNull { it.first == k } } + all).distinct().map { (k, n) -> Choice(n, on = k == land) { land = k } })
            }) { Label(nation(land), ink.cardFaint, size = 14.sp) }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) { Ends(id != null, L("이 주소를 지울까요?"), { wallet.dropAddress(id!!) }, ::save) }
        }
    }
}
