package com.lihua.gameqr

import com.lihua.gameqr.core.Game
import com.lihua.gameqr.core.QrBridgeScript
import com.lihua.gameqr.core.WxAuthPayload
import com.lihua.gameqr.core.WxAuthProtocol
import com.lihua.gameqr.data.GameRepository
import com.lihua.gameqr.qrcode.QrCodeController
import com.lihua.gameqr.qrcode.QrEvent
import com.lihua.gameqr.qrcode.QrUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 以原版 APK 静态分析得到的协议与行为作为基线，验证重建代码。 */
@OptIn(ExperimentalCoroutinesApi::class)
class QrCodeLogicTest {

    private val sampleGame = Game(
        name = "示例游戏",
        appid = "wx1234567890abcdef",
        bundleid = "com.example.game",
    )

    @Test
    fun qrConnectUrl_matchesOriginalFormat() {
        val expected = "https://open.weixin.qq.com/connect/app/qrconnect" +
            "?appid=wx1234567890abcdef&bundleid=com.example.game" +
            "&scope=snsapi_base%2Csnsapi_userinfo%2Csnsapi_friend%2Csnsapi_message&state=weixin"
        assertEquals(expected, WxAuthProtocol.buildQrConnectUrl(sampleGame.appid, sampleGame.bundleid))
    }

    @Test
    fun checksum_matchesOriginalMd5Result() {
        val checksum = WxAuthProtocol.generateChecksum("", 621086720, "com.tencent.mm")
        assertArrayEquals("54b0610025e72532496c09b221344e65".toByteArray(Charsets.UTF_8), checksum)
    }

    @Test
    fun authPayload_matchesOriginalBundleFields() {
        val payload = WxAuthProtocol.buildPayload("CODE_123", "weixin", sampleGame)
        assertEquals("wx_oauth?code=CODE_123&state=weixin", payload.respUrl)
        assertEquals("com.example.game", payload.respState)
        assertEquals("CODE_123", payload.respToken)
        assertEquals("zh_CN", payload.respLang)
        assertEquals(1, payload.commandType)
        assertEquals("CN", payload.respCountry)
        assertEquals(0, payload.baseRespErrCode)
        assertEquals("com.tencent.mm.openapi.token", payload.wxTokenKey)
        assertEquals(621086720, payload.sdkVersion)
        assertEquals("com.tencent.mm", payload.appPackage)
        assertEquals("", payload.messageContent)
        assertEquals("com.example.game.wxapi.WXEntryActivity", payload.targetClassName)
        assertEquals("54b0610025e72532496c09b221344e65", String(payload.checksum, Charsets.UTF_8))
    }

    @Test
    fun parseWxAuthCallback_acceptsOnlyWxOAuthUrls() {
        assertEquals("abc" to "weixin", WxAuthProtocol.parseWxAuthCallback("wx_oauth?code=abc&state=weixin"))
        assertEquals("a+b" to "中文", WxAuthProtocol.parseWxAuthCallback("wx_oauth?code=a%2Bb&state=%E4%B8%AD%E6%96%87"))
        assertNull(WxAuthProtocol.parseWxAuthCallback("https://open.weixin.qq.com/connect/app/qrconnect?appid=wx1"))
        assertNull(WxAuthProtocol.parseWxAuthCallback("wx_oauth?code=abc"))
        assertNull(WxAuthProtocol.parseWxAuthCallback("wx_oauth?state=weixin"))
    }

    @Test
    fun injectedScript_containsQrObserverContract() {
        assertTrue(QrBridgeScript.SCRIPT.contains("document.querySelector('img')"))
        assertTrue(QrBridgeScript.SCRIPT.contains("new MutationObserver(notify)"))
        assertTrue(QrBridgeScript.SCRIPT.contains("window.AndroidQrBridge.onQrCodeChanged(img.src)"))
        assertTrue(QrBridgeScript.SCRIPT.contains("attributeFilter: ['src']"))
        assertEquals("AndroidQrBridge", QrBridgeScript.BRIDGE_NAME)
    }

    @Test
    fun controller_stateMachineAndCountdown() = runTest {
        var dispatched: Pair<WxAuthPayload, Game>? = null
        val controller = QrCodeController(
            game = sampleGame,
            scope = this,
            onDispatchAuth = { payload, game -> dispatched = payload to game },
            countdownSeconds = 300,
            tickMillis = 1000L,
        )

        controller.start()
        val success = controller.uiState.value as QrUiState.Success
        assertTrue(success.qrCodeUrl.contains("appid=wx1234567890abcdef"))
        assertFalse(success.isQrCodeLoaded)

        val firstSrc = "https://wx.qr.example/1.png"
        controller.onEvent(QrEvent.QrCodeLoaded(firstSrc))
        assertEquals(QrUiState.Success(firstSrc, isQrCodeLoaded = true), controller.uiState.value)
        assertEquals(300, controller.remainingSeconds.value)

        // 重复 src 不重启倒计时
        controller.onEvent(QrEvent.QrCodeLoaded(firstSrc))
        assertEquals(300, controller.remainingSeconds.value)

        // 300 秒后触发一次 reloadTick
        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(0, controller.remainingSeconds.value)
        assertEquals(1, controller.reloadTick.value)

        // 回调投递授权载荷、进入 AuthSuccess 并停止倒计时
        controller.onEvent(QrEvent.WxAuthCallback("CODE_X", "weixin"))
        assertEquals(QrUiState.AuthSuccess, controller.uiState.value)
        assertEquals("wx_oauth?code=CODE_X&state=weixin", dispatched?.first?.respUrl)
        assertEquals(sampleGame, dispatched?.second)
        val tickAtAuth = controller.reloadTick.value
        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(tickAtAuth, controller.reloadTick.value)

        controller.stop()
    }

    @Test
    fun retryLoadingClearsDedupeAndRestartsCountdown() = runTest {
        val controller = QrCodeController(
            game = sampleGame,
            scope = this,
            onDispatchAuth = { _, _ -> },
            countdownSeconds = 300,
        )
        controller.start()
        controller.onEvent(QrEvent.QrCodeLoaded("https://wx.qr.example/a.png"))
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(295, controller.remainingSeconds.value)

        controller.onEvent(QrEvent.RetryLoading)
        assertEquals(0, controller.remainingSeconds.value)

        // 刷新后同地址二维码再次加载，应能重新触发倒计时
        controller.onEvent(QrEvent.QrCodeLoaded("https://wx.qr.example/a.png"))
        assertEquals(300, controller.remainingSeconds.value)
    }

    @Test
    fun repositoryParsesGameList() {
        val json = """{"code":200,"message":"ok","data":[
            {"id":7,"name":"测试游戏","icon":"","appid":"wxabc","bundleid":"com.test.game","statistic":1}
        ]}"""
        val games = GameRepository().parseGamesJson(json)
        assertEquals(1, games.size)
        assertEquals("wxabc", games[0].appid)
        assertEquals("com.test.game", games[0].bundleid)
    }

    @Test
    fun repositoryParsesStaticJsonArray() {
        val json = """[{"id":1,"name":"静态游戏","icon":"","appid":"wxstatic","bundleid":"com.static.game"}]"""
        val games = GameRepository().parseGamesJson(json)
        assertEquals(1, games.size)
        assertEquals("wxstatic", games[0].appid)
        assertEquals("com.static.game", games[0].bundleid)
    }

    @Test
    fun bundledAssetContainsFullServerGameList() {
        val candidates = listOf(
            java.io.File("src/main/assets/games.json"),
            java.io.File("app/src/main/assets/games.json"),
        )
        val asset = candidates.firstOrNull { it.exists() } ?: throw AssertionError("assets/games.json not found")
        val games = GameRepository().parseGamesJson(asset.readText(Charsets.UTF_8))
        assertEquals(274, games.size)
        assertEquals("咸鱼之王", games[0].name)
        assertEquals("wxfb0d5667e5cb1c44", games[0].appid)
        assertEquals("com.hortor.games.xyzw", games[0].bundleid)
        assertTrue(games.all { it.appid.isNotBlank() && it.bundleid.isNotBlank() })
    }
}
