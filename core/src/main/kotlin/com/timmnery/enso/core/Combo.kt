package com.timmnery.enso.core

/** 함께 누르는 키 하나. "Ctrl+Shift+T"처럼 적어요. 글자 키는 한글이든 영어든 자판의 자리로 봐요. */
data class Combo(val key: String, val ctrl: Boolean = false, val alt: Boolean = false, val shift: Boolean = false) {
    override fun toString() = listOfNotNull("Ctrl".takeIf { ctrl }, "Alt".takeIf { alt }, "Shift".takeIf { shift }, key).joinToString("+")

    /** 화면에 보여 줄 모양. */
    val label get() = listOfNotNull("Ctrl".takeIf { ctrl }, "Alt".takeIf { alt }, "Shift".takeIf { shift }, SHOWN[key] ?: key).joinToString(" + ")

    /**
     * 페이지가 먼저 쓸 수 있게 양보하는 키. 구글 문서의 Ctrl+K처럼 사이트에도 단축키가 있어서, PC 젠도 사이트가 쓰지 않을 때만 받아요.
     * 탭을 열고 닫거나 옮겨 다니는 키는 페이지가 멈췄을 때도 들어야 해서 양보하지 않아요.
     */
    val polite get() = ctrl && !alt && key.length == 1 && key !in "123456789" && toString() !in FIRM

    /** 단축키로 쓸 수 있는지. 글자를 치거나 복사하고 붙여 넣는 데 필요한 키는 쓸 수 없어요. */
    val usable get() = (ctrl || alt || key.matches(Regex("F\\d+"))) && toString() !in EDIT

    companion object {
        private val SHOWN = mapOf("Left" to "←", "Right" to "→", "Up" to "↑", "Down" to "↓", "=" to "+", "-" to "−", "PageUp" to "PgUp", "PageDown" to "PgDn")
        private val FIRM = setOf("Ctrl+T", "Ctrl+W", "Ctrl+L", "Ctrl+R", "Ctrl+Shift+T", "Ctrl+Shift+P", "Ctrl+Shift+R")
        private val EDIT = setOf("Ctrl+A", "Ctrl+C", "Ctrl+V", "Ctrl+X", "Ctrl+Y", "Ctrl+Z", "Ctrl+Shift+V", "Ctrl+Shift+Z", "Ctrl+Left", "Ctrl+Right", "Ctrl+Up", "Ctrl+Down", "Ctrl+Home", "Ctrl+End",
            "Ctrl+Shift+Left", "Ctrl+Shift+Right", "Ctrl+Shift+Up", "Ctrl+Shift+Down", "Ctrl+Shift+Home", "Ctrl+Shift+End", "Ctrl+Delete", "Ctrl+Enter", "Ctrl+Shift+Enter")

        fun parse(text: String): Combo? {
            val parts = text.split("+").filter { it.isNotEmpty() }; val key = parts.lastOrNull() ?: return null
            val held = parts.dropLast(1); if (key in MODS || held.any { it !in MODS }) return null
            return Combo(key, "Ctrl" in held, "Alt" in held, "Shift" in held)
        }
        private val MODS = setOf("Ctrl", "Alt", "Shift")
    }
}

/**
 * 어떤 키가 무슨 일을 하는지.
 *
 * @param usual 처음부터 정해진 키. 한 가지 일에 키가 여러 개일 수 있어요.
 * @param mine 직접 바꾼 것. 빈 글자면 그 일의 키를 없앤 거예요. 바꾼 키는 원래 그 키를 쓰던 일보다 먼저예요.
 */
class Keymap(private val usual: Map<String, List<Combo>>, private val mine: Map<String, String>) {
    private val own = mine.mapNotNull { (id, text) -> Combo.parse(text)?.let { it to id } }.toMap()
    private val base = usual.filterKeys { it !in mine }.flatMap { (id, all) -> all.map { it to id } }.toMap()

    fun find(c: Combo): String? = own[c] ?: base[c]
    fun of(id: String): List<Combo> = mine[id]?.let { listOfNotNull(Combo.parse(it)?.takeIf { c -> own[c] == id }) } ?: usual[id].orEmpty().filter { it !in own }

    /** 이 일의 키를 바꿨을 때 기억할 것. [c]가 없으면 키를 없애요. 같은 키를 직접 정해 둔 다른 일이 있으면 그쪽의 키는 없어져요. */
    fun change(id: String, c: Combo?): Map<String, String> {
        val rest = mine.mapNotNull { (k, v) -> if (k == id) null else if (c != null && Combo.parse(v) == c) (k to "").takeIf { k in usual } else k to v }.toMap()
        return when { c == null -> if (id in usual) rest + (id to "") else rest; usual[id]?.singleOrNull() == c -> rest; else -> rest + (id to c.toString()) }
    }
}
