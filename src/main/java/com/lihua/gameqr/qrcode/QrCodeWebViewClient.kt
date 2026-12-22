package com.lihua.gameqr.qrcode

import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.lihua.gameqr.core.QrBridgeScript
import com.lihua.gameqr.core.WxAuthProtocol

/** 向 WebView 注入的 JS 桥，接收二维码图片 src 变化事件。 */
class AndroidQrBridge(
    private val onQrCodeChanged: (String) -> Unit,
) {
    @JavascriptInterface
    fun onQrCodeChanged(src: String) {
        onQrCodeChanged(src)
    }
}

/** 注入二维码监听脚本，并拦截微信 OAuth 回调 URL。 */
class QrCodeWebViewClient(
    private val onEvent: (QrEvent) -> Unit,
) : WebViewClient() {

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        view?.evaluateJavascript(QrBridgeScript.SCRIPT, null)
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError,
    ) {
        super.onReceivedError(view, request, error)
        if (request.isForMainFrame) onEvent(QrEvent.WebViewLoadError)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val (code, state) = WxAuthProtocol.parseWxAuthCallback(request.url.toString()) ?: return false
        onEvent(QrEvent.WxAuthCallback(code, state))
        return true
    }
}
