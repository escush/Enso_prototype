package com.timmnery.enso

import android.content.Context
import androidx.core.net.toUri
import mozilla.components.browser.icons.IconRequest
import mozilla.components.browser.icons.preparer.IconPreprarer
import mozilla.components.support.ktx.android.net.hostWithoutCommonPrefixes
import mozilla.components.support.ktx.android.net.isHttpOrHttps

/**
 * 널리 쓰는 사이트 2천 곳의 선명한 아이콘 주소.
 *
 * 엔진 부품에 든 것(MerinoManifestIconPreparer)은 앱을 켤 때마다 목록 전체를 풀어 읽고 주소를 하나씩 해석해서 오래 걸려요.
 * 여기서는 주소와 아이콘만 한 번에 훑어 읽어요. 나오는 아이콘은 똑같아요.
 */
class Known(private val app: Context) : IconPreprarer {
    private val icons: Map<String, String> by lazy {
        runCatching { read(app.assets.open("manifest/manifest.json").use { it.readBytes() }.toString(Charsets.UTF_8)) }.getOrDefault(emptyMap())
    }

    override fun prepare(context: Context, request: IconRequest): IconRequest {
        val uri = request.url.toUri(); if (!uri.isHttpOrHttps) return request
        // 위키백과는 언어마다 주소가 달라도 같은 아이콘이에요.
        val host = uri.host?.let { if (it.endsWith("wikipedia.org")) "wikipedia.org" else uri.hostWithoutCommonPrefixes } ?: return request
        val icon = icons[host] ?: return request
        return request.copy(resources = request.resources + IconRequest.Resource(icon, IconRequest.Resource.Type.MERINO_MANIFEST))
    }

    private fun read(text: String): Map<String, String> {
        val all = HashMap<String, String>(4096); val seen = HashSet<String>(4096); val url = "\"url\": \""; val pic = "\"icon\": \""
        var at = text.indexOf(url)
        while (at >= 0) {
            val from = at + url.length; val end = text.indexOf('"', from); val next = text.indexOf(url, end)
            val host = text.substring(from, end).substringAfter("://").substringBefore('/').let { h -> listOf("www.", "mobile.", "m.").firstOrNull(h::startsWith)?.let(h::removePrefix) ?: h }
            val icon = text.indexOf(pic, end)
            // 같은 사이트가 또 나오면 더 널리 쓰는 앞의 것을 써요.
            if (seen.add(host) && icon >= 0 && (next < 0 || icon < next)) text.substring(icon + pic.length, text.indexOf('"', icon + pic.length)).takeIf { it.isNotBlank() }?.let { all[host] = it }
            at = next
        }
        return all
    }
}
