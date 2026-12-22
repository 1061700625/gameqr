package com.lihua.gameqr.core

import java.net.URLDecoder
import java.security.MessageDigest

/** 游戏条目：appid 为微信开放平台 AppID，bundleid 为目标游戏 Android 包名。 */
data class Game(
    val name: String,
    val appid: String,
    val bundleid: String,
)

/** 与微信 SDK SendAuth.Resp 等价的载荷字段，Android 层负责写入 Bundle/Intent。 */
data class WxAuthPayload(
    val respUrl: String,
    val respState: String,
    val respToken: String,
    val respLang: String = "zh_CN",
    val commandType: Int = 1,
    val respCountry: String = "CN",
    val baseRespErrCode: Int = 0,
    val baseRespErrStr: String? = null,
    val baseRespOpenId: String? = null,
    val baseRespTransaction: String? = null,
    val wxTokenKey: String = WxAuthProtocol.TOKEN_KEY,
    val sdkVersion: Int = WxAuthProtocol.SDK_VERSION,
    val appPackage: String = WxAuthProtocol.APP_PACKAGE,
    val messageContent: String = "",
    val messageToken: String? = null,
    val checksum: ByteArray,
    val targetClassName: String,
)

/** 复刻自原版 HandleWxAuthCallbackUseCase 的协议常量与算法。 */
object WxAuthProtocol {
    const val SDK_VERSION = 621086720
    const val APP_PACKAGE = "com.tencent.mm"
    const val TOKEN_KEY = "com.tencent.mm.openapi.token"
    const val SALT = "mMcShCsTr"
    const val QR_STATE = "weixin"
    const val QR_SCOPE = "snsapi_base%2Csnsapi_userinfo%2Csnsapi_friend%2Csnsapi_message"
    const val QR_CONNECT_HOST = "https://open.weixin.qq.com/connect/app/qrconnect"

    /** 原版中需要先投递授权、再延迟拉起启动界面的游戏。 */
    val MANUAL_LAUNCH_GAMES: Set<String> = setOf("com.rivergame.ap.worldbattle")

    /** 拼接微信扫码授权页 URL。 */
    fun buildQrConnectUrl(appid: String, bundleid: String): String =
        "$QR_CONNECT_HOST?appid=$appid&bundleid=$bundleid&scope=$QR_SCOPE&state=$QR_STATE"

    /**
     * 生成 _mmessage_checksum：
     * (str + sdkVersion + appPackage + "mMcShCsTr").substring(1, 9) 的 MD5 十六进制字符串，转 UTF-8 字节。
     */
    fun generateChecksum(str: String?, sdkVersion: Int, appPackage: String): ByteArray {
        val raw = str.orEmpty() + sdkVersion.toString() + appPackage + SALT
        val segment = if (raw.length >= 9) raw.substring(1, 9) else raw.drop(1).take(8)
        return md5Hex(segment.toByteArray(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
    }

    fun md5Hex(input: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(input).joinToString("") { "%02x".format(it) }

    /** 构造发往目标游戏 WXEntryActivity 的授权载荷。 */
    fun buildPayload(code: String, state: String, game: Game): WxAuthPayload = WxAuthPayload(
        respUrl = "wx_oauth?code=$code&state=$state",
        respState = game.bundleid,
        respToken = code,
        checksum = generateChecksum("", SDK_VERSION, APP_PACKAGE),
        targetClassName = "${game.bundleid}.wxapi.WXEntryActivity",
    )

    /**
     * 判定并解析微信 OAuth 回调 URL。
     * 条件与原版 WebViewClient 一致：以 "wx" 开头且包含 "oauth?code"，且 code/state 均非空。
     */
    fun parseWxAuthCallback(url: String): Pair<String, String>? {
        if (!url.startsWith("wx") || !url.contains("oauth?code")) return null
        val params = url.substringAfter('?', "").split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else decode(part.substring(0, idx)) to decode(part.substring(idx + 1))
        }.toMap()
        val code = params["code"] ?: return null
        val state = params["state"] ?: return null
        return code to state
    }

    /** 与 Android Uri 解码一致：%XX 解码，'+' 保持字面量（URLDecoder 会把 '+' 转成空格，先转义）。 */
    private fun decode(value: String): String =
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
}

/** 页面加载完成后注入的 JS：监听首个 img 的 src 变更并通知 AndroidQrBridge。 */
object QrBridgeScript {
    const val BRIDGE_NAME = "AndroidQrBridge"

    const val SCRIPT = """
(function() {
    var lastSrc = '';
    function notify() {
        var img = document.querySelector('img');
        if (img && img.src && img.src !== lastSrc) {
            lastSrc = img.src;
            if (window.AndroidQrBridge && window.AndroidQrBridge.onQrCodeChanged) {
                window.AndroidQrBridge.onQrCodeChanged(img.src);
            }
        }
    }
    notify();
    var observer = new MutationObserver(notify);
    observer.observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['src']
    });
})();
"""
}
