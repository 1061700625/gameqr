package com.lihua.gameqr.qrcode

import com.lihua.gameqr.core.Game
import com.lihua.gameqr.core.WxAuthPayload
import com.lihua.gameqr.core.WxAuthProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface QrUiState {
    data object Initial : QrUiState
    data class Success(
        val qrCodeUrl: String,
        val isQrCodeLoaded: Boolean = false,
    ) : QrUiState

    data class Error(val message: String) : QrUiState
    data object AuthSuccess : QrUiState
}

sealed interface QrEvent {
    data object NavigateBack : QrEvent
    data class QrCodeLoaded(val url: String) : QrEvent
    data object RetryLoading : QrEvent
    data object WebViewLoadError : QrEvent
    data class WxAuthCallback(val code: String, val state: String) : QrEvent
}

/**
 * 扫码登录状态机：二维码 URL 生成与去重、300 秒倒计时触发出刷新、
 * 微信 OAuth 回调 → 构造授权载荷 → 投递给目标游戏。
 */
class QrCodeController(
    private val game: Game,
    private val scope: CoroutineScope,
    private val onDispatchAuth: (WxAuthPayload, Game) -> Unit,
    private val onNavigateBack: () -> Unit = {},
    private val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    private val tickMillis: Long = 1000L,
) {
    private val _uiState = MutableStateFlow<QrUiState>(QrUiState.Initial)
    val uiState: StateFlow<QrUiState> = _uiState.asStateFlow()

    private val _remainingSeconds = MutableStateFlow(0)
    val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

    private val _reloadTick = MutableStateFlow(0)
    val reloadTick: StateFlow<Int> = _reloadTick.asStateFlow()

    private var countdownJob: Job? = null
    private var lastQrUrl: String? = null

    fun start() {
        _uiState.value = QrUiState.Success(WxAuthProtocol.buildQrConnectUrl(game.appid, game.bundleid))
    }

    fun onEvent(event: QrEvent) {
        when (event) {
            is QrEvent.QrCodeLoaded -> onQrCodeLoaded(event.url)
            is QrEvent.WxAuthCallback -> handleWxAuthCallback(event.code, event.state)
            QrEvent.RetryLoading -> {
                lastQrUrl = null
                _remainingSeconds.value = 0
                cancelCountdown()
            }
            QrEvent.WebViewLoadError -> {
                cancelCountdown()
                _uiState.value = QrUiState.Error("网页加载失败")
            }
            QrEvent.NavigateBack -> {
                stop()
                onNavigateBack()
            }
        }
    }

    private fun onQrCodeLoaded(url: String) {
        if (url.isEmpty() || url == lastQrUrl) return
        lastQrUrl = url
        _uiState.value = QrUiState.Success(url, isQrCodeLoaded = true)
        startCountdown()
    }

    private fun startCountdown() {
        cancelCountdown()
        _remainingSeconds.value = countdownSeconds
        countdownJob = scope.launch {
            while (_remainingSeconds.value > 0) {
                delay(tickMillis)
                _remainingSeconds.value = _remainingSeconds.value - 1
            }
            _reloadTick.value = _reloadTick.value + 1
        }
    }

    private fun handleWxAuthCallback(code: String, state: String) {
        val payload = WxAuthProtocol.buildPayload(code, state, game)
        onDispatchAuth(payload, game)
        cancelCountdown()
        _uiState.value = QrUiState.AuthSuccess
    }

    fun stop() {
        cancelCountdown()
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
    }

    companion object {
        const val DEFAULT_COUNTDOWN_SECONDS = 300
    }
}
