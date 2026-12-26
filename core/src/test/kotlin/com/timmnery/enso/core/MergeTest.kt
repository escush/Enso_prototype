package com.timmnery.enso.core

import kotlin.random.Random
import kotlin.test.*

class MergeTest {
    private fun l(s: String) = s.map { it.toString() }
    private fun m(base: String, local: String, remote: String) = mergeOrder(l(base), l(local), l(remote)).joinToString("")

    @Test fun order() {
        assertEquals("abc", m("abc", "abc", "abc"))
        assertEquals("cab", m("abc", "abc", "cab"))      // PC에서만 순서를 바꿈
        assertEquals("cab", m("abc", "cab", "abc"))      // 폰에서만 순서를 바꿈
        assertEquals("abxcy", m("abc", "abxc", "abcy"))  // 양쪽에서 더함
        assertEquals("ac", m("abc", "ac", "abc"))        // 폰에서 뺌
        assertEquals("ac", m("abc", "abc", "ac"))        // PC에서 뺌
        assertEquals("cybxa", m("abc", "cbxa", "abcy"))  // 폰에서 옮기고, PC에서 c 뒤에 더함
        assertEquals("abcz", m("", "z", "abc"))          // 첫 동기화
    }

    @Test fun nothingLostOrDoubled() {
        val r = Random(7)
        repeat(20_000) {
            val base = ('a'..'h').filter { r.nextInt(4) > 0 }.shuffled(r).map { it.toString() }
            fun side(extra: CharRange) = (base.filter { r.nextInt(5) > 0 } + extra.filter { r.nextBoolean() }.map { it.toString() }).let { if (r.nextBoolean()) it.shuffled(r) else it }
            val local = side('m'..'o'); val remote = side('r'..'t')
            val out = mergeOrder(base, local, remote)
            val want = (local.toSet() + remote.toSet()).filter { it !in base || (it in local && it in remote) }.toSet()
            assertEquals(want, out.toSet()); assertEquals(out.size, out.toSet().size)
            assertEquals(out, mergeOrder(remote, out, remote), "한 번 더 합쳐도 그대로여야 해요")
        }
    }

    @Test fun hawkVector() = assertEquals( // Hawk 문서 예제에서 ext만 뺀 값
        "Hawk id=\"dh37fgj492je\", ts=\"1353832234\", nonce=\"j4h3g2\", mac=\"" + "nfp3t5BVkMvjhU3PrD0ftTp7NcVpETEX2HEi/Fo4S2g=" + "\"",
        hawk("dh37fgj492je", "werxhqb98rpaxn39848xrunpaw3489ruxnpa98w4rxn", "GET", "http://example.com:8000/resource/1?b=1&a=2", 1353832234, "j4h3g2"))

    @Test fun crypto() {
        val k = KeyBundle(ByteArray(32) { it.toByte() }, ByteArray(32) { (it * 3).toByte() })
        val s = "한글과 😀 {\"a\":1}"
        assertEquals(s, k.decrypt(k.encrypt(s)))
        assertFailsWith<SyncCryptoException> { k.decrypt(k.encrypt(s).replace("\"hmac\":\"", "\"hmac\":\"0")) }
        assertFailsWith<SyncCryptoException> { KeyBundle(ByteArray(32), ByteArray(32)).decrypt(k.encrypt(s)) }
    }

    /** 무작위로 고쳐도 탭이 사라지거나 두 번 보이지 않아야 해요. */
    @Test fun libraryStaysWhole() {
        val r = Random(11)
        repeat(300) { round ->
            var lib = SyncState.fresh("A").library.addSpace("B").addSpace("C")
            val alive = mutableSetOf<String>()
            fun shown(): List<String> {
                fun ids(n: Node): List<String> = when (n) { is Node.Tab -> listOf(n.id); is Node.Split -> n.tabs.map { it.id }; is Node.Folder -> n.children.flatMap(::ids) }
                return lib.spaces.flatMap { (lib.pinned(it.id) + lib.open(it.id)).flatMap(::ids) } + lib.tabs.filter { it.essential }.map { it.id }
            }
            repeat(40) { step ->
                val space = lib.spaces.random(r).id
                val folder = lib.folders.filter { lib.spaceOf(it.id) == space }.randomOrNull(r)?.id?.takeIf { r.nextBoolean() }
                val any = alive.randomOrNull(r)
                val place = Place(space, folder, alive.randomOrNull(r))
                when (r.nextInt(12)) {
                    0, 1, 2 -> { val id = Library.newTabId(); lib = lib.addTab("https://e.com/$step", "t$step", place, folder != null || r.nextBoolean(), id = id); alive += id }
                    3 -> any?.let { lib = lib.move(it, place, r.nextBoolean()) }
                    4 -> any?.let { lib = lib.toEssential(it) }
                    5 -> any?.let { lib = lib.removeTab(it); alive -= it }
                    6 -> lib = lib.addFolder("f$step", place.copy(before = null), alive.shuffled(r).take(r.nextInt(3)))
                    7 -> lib.folders.randomOrNull(r)?.let { lib = if (r.nextBoolean()) lib.removeFolder(it.id, true) else lib.move(it.id, place) }
                    8 -> { val two = alive.filter { lib.splitWith(it) == null && lib[it]?.essential == false && lib.spaceOf(it) == space && lib[it]?.folder == null }.take(2)
                        if (two.size == 2) lib = lib.put(Rec("s$step", Kind.SPLIT, kotlinx.serialization.json.JsonObject(mapOf("tabs" to two.json(), "workspaceUuid" to space.json(), "pinned" to true.json())))) }
                    9, 10 -> if (alive.size > 2) lib = lib.split(alive.shuffled(r).take(2 + r.nextInt(3)), listOf("vsep", "hsep", "grid").random(r))
                    11 -> any?.let { lib = lib.leaveSplit(it) }
                }
                for (s in lib.kind(Kind.SPLIT)) assertTrue(s.list("tabs").size in 2..Library.MAX_SPLIT, "round $round step $step: 나눠 보기 칸 수")
                val now = shown()
                assertEquals(alive, now.toSet(), "round $round step $step"); assertEquals(alive.size, now.size, "round $round step $step")
            }
            assertEquals(lib.recs.keys, SyncState.fromJson(SyncState(lib).toJson()).library.recs.keys)
        }
    }

    /** 나눠 보기는 첫 탭이 있던 자리에 생기고, 빼면 바로 아래에 남아요. */
    @Test fun closingKeepsPinned() {
        fun tab(vararg d: Pair<String, kotlinx.serialization.json.JsonElement>) = Rec("t", Kind.TAB, kotlinx.serialization.json.JsonObject(mapOf(*d)))
        val yes = kotlinx.serialization.json.JsonPrimitive(true); val no = kotlinx.serialization.json.JsonPrimitive(false)
        assertEquals(true, tab("pinned" to no).normal)
        assertEquals(false, tab("pinned" to yes).normal); assertEquals(false, tab().normal)
        assertEquals(false, tab("pinned" to yes, "essential" to yes).normal); assertEquals(false, tab("pinned" to no, "essential" to yes).normal)
    }

    @Test fun splitKeepsPlace() {
        var lib = SyncState.fresh("A").library; val space = lib.spaces.first().id
        for (n in listOf("a", "b", "c", "d")) lib = lib.addTab("https://$n.com", n, Place(space), true, id = n)
        fun order() = lib.pinned(space).joinToString(" ") { n -> when (n) { is Node.Split -> n.tabs.joinToString("+") { it.id }; else -> n.id } }
        lib = lib.split(listOf("b", "d"), "vsep"); assertEquals("a b+d c", order())
        lib = lib.split(listOf("d", "a"), "grid"); assertEquals("b+d+a c", order())
        lib = lib.leaveSplit("d"); assertEquals("b+a d c", order())
        lib = lib.leaveSplit("b"); assertEquals("a b d c", order()); assertEquals(0, lib.kind(Kind.SPLIT).size)
        // 분할 화면 메뉴: 자리 바꾸기, 끝내기, 한 칸 닫기
        lib = lib.split(listOf("a", "b"), "vsep"); assertEquals("a+b d c", order())
        lib = lib.swapSplit("a"); assertEquals("b+a d c", order())
        assertEquals("b a d c", lib.endSplit("a").let { val was = lib; lib = it; order().also { lib = was } })
        lib = lib.split(listOf("a", "d", "c"), "grid"); assertEquals("b+a+d+c", order())
        lib = lib.swapSplit("d"); assertEquals("c+d+a+b", order())
        lib = lib.endSplit("a"); assertEquals("c d a b", order()); assertEquals(0, lib.kind(Kind.SPLIT).size)
        lib = lib.split(listOf("c", "d"), "hsep").removeTab("c"); assertEquals("d a b", order()); assertEquals(0, lib.kind(Kind.SPLIT).size)
    }
}
