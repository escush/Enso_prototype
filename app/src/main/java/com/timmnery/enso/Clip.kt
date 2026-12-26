package com.timmnery.enso

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
import android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.timmnery.enso.core.Shared
import kotlinx.coroutines.launch
import mozilla.components.support.base.log.Log

/** 다른 앱의 공유 버튼에서 엔소를 눌렀을 때. 보던 앱을 떠나지 않고 바로 스크랩하고, 아래에 작은 카드로 잠깐 알려 줘요. */
class Clip : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null || intent?.action != Intent.ACTION_SEND) { finish(); return }
        window.setGravity(Gravity.BOTTOM); window.setLayout(MATCH_PARENT, WRAP_CONTENT)
        window.addFlags(FLAG_NOT_TOUCH_MODAL or FLAG_WATCH_OUTSIDE_TOUCH)
        setContentView(R.layout.clip)
        val root = findViewById<View>(R.id.clip); val pad = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, all -> v.setPadding(v.paddingLeft, 0, v.paddingRight, pad + all.getInsets(WindowInsetsCompat.Type.systemBars()).bottom); all }

        val text = intent.getStringExtra(Intent.EXTRA_TEXT); val got = Shared.read(text, intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TITLE)); val url = got.url
        if (url == null) {
            if (got.title.isEmpty()) finish()
            else card(L("링크를 찾지 못했어요"), got.title, L("검색")) { go(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, text)) }
            return
        }
        core.scope.launch {
            val saved = try { core.scraps.keep(url, got.title) { name -> findViewById<TextView>(R.id.clip_name).text = name } } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Log.log(Log.Priority.WARN, "enso", e, "clip"); null }
            card(when (saved) { true -> L("Link Library에 저장했어요"); false -> L("이미 저장한 링크예요"); null -> L("저장하지 못했어요. 다시 해 주세요") }, got.title.ifEmpty { url.short() }, L("열기")) { go(Intent(Intent.ACTION_VIEW, url.toUri())) }
        }
    }

    private fun card(head: String, sub: String, button: String, act: () -> Unit) {
        if (isFinishing || isDestroyed) return
        findViewById<TextView>(R.id.clip_head).text = head; findViewById<TextView>(R.id.clip_name).text = sub
        findViewById<TextView>(R.id.clip_open).apply { this.text = button; setOnClickListener { act() } }
        val body = findViewById<View>(R.id.clip_card)
        body.translationY = 40 * resources.displayMetrics.density; body.alpha = 0f; body.visibility = View.VISIBLE
        body.animate().translationY(0f).alpha(1f).setDuration(220).start()
        body.postDelayed({ body.animate().translationY(40 * resources.displayMetrics.density).alpha(0f).setDuration(180).withEndAction { finish() }.start() }, 2_800 * SLOW)
    }

    private fun go(what: Intent) { startActivity(what.setClass(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    /** 카드 바깥을 누르면 바로 비켜 줘요. 누른 것은 보던 앱이 받아요. */
    override fun onTouchEvent(event: MotionEvent): Boolean { if (event.action == MotionEvent.ACTION_OUTSIDE) finish(); return super.onTouchEvent(event) }
    override fun finish() { super.finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
}
