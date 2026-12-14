package br.roadlive.network

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import br.roadlive.diagnostics.AppLog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class RtspState { IDLE, CONNECTING, PLAYING, RECONNECTING, FAILED }

/**
 * Player RTSP de baixa latência com reconexão automática (backoff exponencial até 15 s).
 * Perfis (URL, usuário/senha) vêm do Room (CameraProfile).
 */
@OptIn(UnstableApi::class)
class RtspPlayerController(
    private val ctx: Context,
    private val net: DualNetworkManager,
    private val scope: CoroutineScope,
) {
    var player: ExoPlayer? = null
        private set

    private val _state = MutableStateFlow(RtspState.IDLE)
    val state: StateFlow<RtspState> = _state

    private var url: String = ""
    private var retryJob: Job? = null
    private var attempt = 0
    private var wanted = false

    fun start(rtspUrl: String) {
        url = rtspUrl
        wanted = true
        attempt = 0
        open()
    }

    fun stop() {
        wanted = false
        retryJob?.cancel()
        player?.release(); player = null
        _state.value = RtspState.IDLE
    }

    private fun open() {
        player?.release()
        _state.value = if (attempt == 0) RtspState.CONNECTING else RtspState.RECONNECTING

        val wifi = net.cameraSocketFactory()
        if (wifi == null) {
            AppLog.w("RTSP", "Wi-Fi da câmera indisponível; aguardando…")
            scheduleRetry(); return
        }

        // Buffer mínimo = latência mínima.
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(250, 1000, 100, 250)
            .build()

        val source = RtspMediaSource.Factory()
            .setForceUseRtpTcp(true)             // TCP é mais estável em Wi-Fi de dashcam
            .setSocketFactory(wifi)              // força o tráfego pela interface Wi-Fi
            .setTimeoutMs(8000)
            .createMediaSource(MediaItem.fromUri(Uri.parse(url)))

        player = ExoPlayer.Builder(ctx).setLoadControl(load).build().also { p ->
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(s: Int) {
                    if (s == Player.STATE_READY) { attempt = 0; _state.value = RtspState.PLAYING }
                }
                override fun onPlayerError(e: PlaybackException) {
                    AppLog.e("RTSP", "Queda do stream (${e.errorCodeName}) url=$url", e)
                    scheduleRetry()
                }
            })
            p.setMediaSource(source)
            p.prepare()
            p.playWhenReady = true
        }
    }

    private fun scheduleRetry() {
        if (!wanted) return
        retryJob?.cancel()
        retryJob = scope.launch {
            attempt++
            val waitMs = minOf(15_000L, 1000L * (1 shl minOf(attempt, 4)))
            AppLog.i("RTSP", "Reconectando em ${waitMs}ms (tentativa $attempt)")
            _state.value = RtspState.RECONNECTING
            delay(waitMs)
            if (wanted) open()
        }
    }
}
