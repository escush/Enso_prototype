package com.timmnery.enso

import android.content.Context
import mozilla.components.browser.errorpages.ErrorPages
import mozilla.components.concept.engine.request.ErrorType
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.request.RequestInterceptor

/** 연결에 실패했을 때의 안내 화면과, 다른 앱을 여는 주소를 처리해요. */
class Interceptor(private val context: Context, private val browser: () -> Browser) : RequestInterceptor {
    override fun onErrorRequest(session: EngineSession, errorType: ErrorType, uri: String?): RequestInterceptor.ErrorResponse {
        if (errorType == ErrorType.ERROR_SECURITY_BAD_CERT || errorType == ErrorType.ERROR_SECURITY_SSL) context.core.guard.refused(uri)
        if (errorType in OFFLINE) browser().lose(session)
        return RequestInterceptor.ErrorResponse(ErrorPages.createUrlEncodedErrorPage(context, errorType, uri))
    }

    override fun onLoadRequest(
        engineSession: EngineSession, uri: String, lastUri: String?, hasUserGesture: Boolean, isSameDomain: Boolean,
        isRedirect: Boolean, isDirectNavigation: Boolean, isSubframeRequest: Boolean,
    ): RequestInterceptor.InterceptionResponse? {
        if (isSubframeRequest) return null
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme in WEB) return if (browser().redirect(engineSession, uri, hasUserGesture)) RequestInterceptor.InterceptionResponse.Deny else null
        // 페이지가 PDF를 받게 할 때 엔진은 빈 주소를 먼저 물어봐요. 막으면 받기도 취소돼요.
        if (scheme.isEmpty()) return null
        // intent:, market:, tel: 처럼 다른 앱을 여는 주소.
        browser().outside(uri, hasUserGesture)
        return RequestInterceptor.InterceptionResponse.Deny
    }

    override fun interceptsAppInitiatedRequests() = false

    private companion object { val OFFLINE = setOf(ErrorType.ERROR_OFFLINE, ErrorType.ERROR_UNKNOWN_HOST, ErrorType.ERROR_NET_TIMEOUT, ErrorType.ERROR_NET_INTERRUPT, ErrorType.ERROR_NET_RESET, ErrorType.ERROR_UNKNOWN_PROXY_HOST, ErrorType.ERROR_PROXY_CONNECTION_REFUSED)
        val WEB = setOf("http", "https", "about", "data", "blob", "javascript", "moz-extension", "resource", "view-source", "file", "content", "ws", "wss", "chrome") }
}
