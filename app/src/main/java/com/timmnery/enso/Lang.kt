package com.timmnery.enso

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.Process
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * 화면의 언어. 코드에는 한국어를 그대로 쓰고, 영어로 볼 때만 res/raw/en.txt에서 짝을 찾아 바꿔요.
 * 목록처럼 한 번 만들어 두고 쓰는 글이 많아서, 언어는 앱이 켜질 때 한 번만 정해요.
 */
object Lang {
    var en = false; private set
    /** 앱에서 고른 언어와 상관없는, 폰의 언어. */
    var phone: Locale = Locale.KOREAN; private set
    val locale: Locale get() = if (en) Locale.ENGLISH else Locale.KOREAN
    internal var words: Map<String, String> = emptyMap(); private set

    fun start(app: Context) {
        phone = system(app); en = would(app, picked(app))
        if (en) words = app.resources.openRawResource(R.raw.en).bufferedReader().useLines { lines ->
            lines.mapNotNull { l -> val at = l.indexOf('\t'); if (at < 0) null else l.take(at).replace("\\n", "\n") to l.substring(at + 1).replace("\\n", "\n") }.toMap()
        }
        // 안드로이드 13부터는 고른 언어를 폰이 기억하고, 그 전에는 앱이 켤 때마다 알려 줘야 해요.
        if (Build.VERSION.SDK_INT < 33) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(picked(app)))
    }

    /** 고른 언어. 빈 글이면 폰의 언어를 따라요. */
    fun picked(c: Context): String =
        (if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags() else prefs(c).getString("lang", "").orEmpty())
            .let { if (it.isEmpty()) "" else if (it.startsWith("ko")) "ko" else "en" }

    fun pick(c: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        else prefs(c).edit().putString("lang", tag).commit()
    }

    /** 이 언어를 고르면 영어로 보이는지. */
    fun would(c: Context, tag: String) = !(tag.ifEmpty { system(c).language }).startsWith("ko")

    /** 켜진 뒤에 언어가 바뀌었는지. 막 켜졌을 때는 보지 않아서, 다시 켜기가 되풀이되지 않아요. */
    fun changed(c: Context) = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() > 5000 && would(c, picked(c)) != en

    private fun system(c: Context) = LocaleManagerCompat.getSystemLocales(c)[0] ?: Locale.getDefault()
    private fun prefs(c: Context) = c.getSharedPreferences("lang", Context.MODE_PRIVATE)
}

private val SLOT = Regex("""\{(\d)(?:\|([^|}]*)\|([^}]*))?\}(?:([’”]?)(을|를|은|는|이|가|과|와|으로|로)(?=[ ,.?!]|$))?""")

/** 지금 언어로 바꾼 글. {0}에는 뒤의 값이 차례로 들어가고, {0|tab|tabs}는 값이 1이면 앞, 아니면 뒤의 말이 돼요. 값 뒤의 조사는 값에 맞춰 골라요. */
fun L(text: String, vararg args: Any?): String {
    val said = Lang.words[text] ?: text
    return if (args.isEmpty()) said else SLOT.replace(said) { m ->
        val value = args.getOrNull(m.groupValues[1].toInt()).toString()
        val word = if ('|' !in m.value) value else if (value == "1") m.groupValues[2] else m.groupValues[3]
        word + m.groupValues[4] + m.groupValues[5].let { if (it.isEmpty()) it else com.timmnery.enso.core.josa(word, it) }
    }
}

/** 앱을 껐다 켜 주는 화면. 다른 프로세스에서 잠깐 떠서, 원래 앱을 끄고 새로 열어요. */
class Again : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getIntExtra("pid", 0).let { if (it > 0) Process.killProcess(it) }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish(); Runtime.getRuntime().exit(0)
    }
}
