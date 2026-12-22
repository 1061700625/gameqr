package com.lihua.gameqr

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.lihua.gameqr.core.Game
import com.lihua.gameqr.core.QrBridgeScript
import com.lihua.gameqr.core.WxAuthPayload
import com.lihua.gameqr.core.WxAuthProtocol
import com.lihua.gameqr.qrcode.AndroidQrBridge
import com.lihua.gameqr.qrcode.QrCodeController
import com.lihua.gameqr.qrcode.QrCodeWebViewClient
import com.lihua.gameqr.qrcode.QrEvent
import com.lihua.gameqr.qrcode.QrUiState
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class QrCodeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_APPID = "extra_appid"
        const val EXTRA_BUNDLEID = "extra_bundleid"
        const val EXTRA_GAME_NAME = "extra_game_name"

        private const val WECHAT_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 13_3 like Mac OS X) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Mobile/15E148 MicroMessenger/7.0.12(0x17000c11) " +
                "NetType/WIFI Language/zh_CN"

        fun intent(context: Context, game: Game): Intent =
            Intent(context, QrCodeActivity::class.java).apply {
                putExtra(EXTRA_APPID, game.appid)
                putExtra(EXTRA_BUNDLEID, game.bundleid)
                putExtra(EXTRA_GAME_NAME, game.name)
            }
    }

    private lateinit var countdownBar: ProgressBar
    private lateinit var webView: WebView
    private lateinit var controller: QrCodeController
    private var loadedUrl: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_code)

        val appid = intent.getStringExtra(EXTRA_APPID).orEmpty()
        val bundleid = intent.getStringExtra(EXTRA_BUNDLEID).orEmpty()
        val gameName = intent.getStringExtra(EXTRA_GAME_NAME).orEmpty()
        val game = Game(name = gameName, appid = appid, bundleid = bundleid)

        countdownBar = findViewById(R.id.countdownBar)
        countdownBar.max = QrCodeController.DEFAULT_COUNTDOWN_SECONDS
        findViewById<TextView>(R.id.titleView).text = gameName.ifBlank { "扫码登录" }

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = WECHAT_UA
            webChromeClient = WebChromeClient()
            addJavascriptInterface(
                AndroidQrBridge { src -> controller.onEvent(QrEvent.QrCodeLoaded(src)) },
                QrBridgeScript.BRIDGE_NAME,
            )
            webViewClient = QrCodeWebViewClient { event -> controller.onEvent(event) }
        }
        findViewById<FrameLayout>(R.id.webViewContainer).addView(webView, MATCH_PARENT, MATCH_PARENT)

        val navigateBack = { controller.onEvent(QrEvent.NavigateBack) }
        findViewById<Button>(R.id.closeButton).setOnClickListener { navigateBack() }
        findViewById<Button>(R.id.reloadButton).setOnClickListener {
            if (loadedUrl != null) webView.reload() else controller.start()
            controller.onEvent(QrEvent.RetryLoading)
        }

        val dispatcher = AuthCallbackDispatcher(this)
        controller = QrCodeController(
            game = game,
            scope = lifecycleScope,
            onDispatchAuth = { payload, target -> dispatcher.dispatch(payload, target) },
            onNavigateBack = { finish() },
        )

        controller.uiState.onEach { state ->
            if (state is QrUiState.Success && !state.isQrCodeLoaded &&
                state.qrCodeUrl.isNotEmpty() && state.qrCodeUrl != loadedUrl
            ) {
                loadedUrl = state.qrCodeUrl
                webView.loadUrl(state.qrCodeUrl)
            }
        }.launchIn(lifecycleScope)

        controller.remainingSeconds.onEach { seconds ->
            countdownBar.progress = seconds
        }.launchIn(lifecycleScope)

        controller.reloadTick.drop(1).onEach {
            if (loadedUrl != null) webView.reload()
        }.launchIn(lifecycleScope)

        controller.start()
    }

    override fun onDestroy() {
        controller.stop()
        webView.destroy()
        super.onDestroy()
    }
}

/** 将授权载荷以显式 Intent 投递至目标游戏的 WXEntryActivity。 */
private class AuthCallbackDispatcher(
    private val context: Context,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    fun dispatch(payload: WxAuthPayload, game: Game) {
        val intent = Intent().apply {
            setClassName(game.bundleid, payload.targetClassName)
            putExtras(payload.toBundle())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)

        if (game.bundleid in WxAuthProtocol.MANUAL_LAUNCH_GAMES) {
            handler.postDelayed({
                val launchIntent = context.packageManager.getLaunchIntentForPackage(game.bundleid)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launchIntent)
                }
            }, 500L)
        }
    }
}

private fun WxAuthPayload.toBundle(): Bundle = Bundle().apply {
    putString("_wxapi_sendauth_resp_url", respUrl)
    putString("_wxapi_sendauth_resp_state", respState)
    putString("_wxapi_sendauth_resp_token", respToken)
    putString("_wxapi_baseresp_transaction", baseRespTransaction)
    putString("_wxapi_sendauth_resp_lang", respLang)
    putInt("_wxapi_command_type", commandType)
    putString("_wxapi_sendauth_resp_country", respCountry)
    putInt("_wxapi_baseresp_errcode", baseRespErrCode)
    putString("_wxapi_baseresp_errstr", baseRespErrStr)
    putString("_wxapi_baseresp_openId", baseRespOpenId)
    putString("wx_token_key", wxTokenKey)
    putInt("_mmessage_sdkVersion", sdkVersion)
    putString("_mmessage_appPackage", appPackage)
    putString("_mmessage_content", messageContent)
    putString("_message_token", messageToken)
    putByteArray("_mmessage_checksum", checksum)
}
