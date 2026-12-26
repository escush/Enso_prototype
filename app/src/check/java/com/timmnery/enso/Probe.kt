package com.timmnery.enso

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.lang.ref.WeakReference

/** 화면에 보이는 글자와 버튼의 자리를 알려주는 시험용 도우미. */
class Probe : ContentProvider(), Application.ActivityLifecycleCallbacks {
    private var top = WeakReference<Activity>(null)
    companion object { var me: Probe? = null }
    override fun onCreate(): Boolean { me = this; (context!!.applicationContext as? Application ?: return true).registerActivityLifecycleCallbacks(this); return true }

    fun ui(): String { val out = StringBuilder(); top.get()?.window?.decorView?.let { look(it, out) }; return out.toString() }
    private fun look(v: View, out: StringBuilder) {
        if (v.visibility != View.VISIBLE) return
        if (v is RootForTest) { val at = IntArray(2).also(v::getLocationOnScreen); walk(v.semanticsOwner.unmergedRootSemanticsNode, at, out) }
        if (v is ViewGroup) for (i in 0 until v.childCount) look(v.getChildAt(i), out)
    }
    private fun walk(n: SemanticsNode, at: IntArray, out: StringBuilder) {
        val c = n.config; val b = n.boundsInRoot
        val t = c.getOrNull(SemanticsProperties.EditableText)?.text?.ifEmpty { null } ?: c.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
        if (!t.isNullOrBlank() && b.width > 0 && b.height > 0) out.append("${b.left.toInt() + at[0]},${b.top.toInt() + at[1]},${b.right.toInt() + at[0]},${b.bottom.toInt() + at[1]}|${t.replace('\n', ' ').replace('|', '/')}¦")
        n.children.forEach { walk(it, at, out) }
    }

    override fun onActivityResumed(a: Activity) { top = WeakReference(a) }
    override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri) = null
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** adb에서 물어보면 화면의 글자를 답하고, 시키면 떠 있는 알림을 눌러요(-a press --es t 제목). */
class Ask : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != "press") { resultData = Probe.me?.ui().orEmpty(); return }
        val all = c.getSystemService(android.app.NotificationManager::class.java).activeNotifications.map { it.notification }
        val n = all.firstOrNull { i.getStringExtra("t").orEmpty() in it.extras.getCharSequence("android.title").toString() }
        n?.contentIntent?.send(); resultData = n?.let { "눌렀음" } ?: all.joinToString { it.extras.getCharSequence("android.title").toString() }
    }
}
