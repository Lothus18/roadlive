package br.roadlive.stream

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import br.roadlive.diagnostics.AppLog
import kotlinx.coroutines.*

/**
 * Serviço de transmissão RTMP/RTMPS.
 *
 * ESQUELETO — o que falta ligar (precisa de teste em aparelho real, não é possível validar aqui):
 *  1. Fonte de vídeo: decodificar o RTSP (Media3) para uma Surface de entrada do compositor OpenGL.
 *     No RootEncoder isso é a classe `GenericStream` + `GlStreamInterface`, que aceita Surface
 *     como fonte e permite `setFilter(...)`/`ImageObjectFilterRender` para sobrepor o HUD.
 *  2. HUD: renderizar os widgets em um Bitmap a ~2 fps (mesmo HudBitmapRenderer do offline,
 *     alimentado por TelemetryBus.flow) e aplicar como filtro de imagem no GL.
 *  3. Áudio: AudioProfile.ORIGINAL → microfone do celular (ou áudio do RTSP); MUTE → sem fonte;
 *     ROAD_SOUND em tempo real é opcional/experimental (ver AudioProfile).
 *  4. Rede: socket RTMP deve sair pelo CELULAR — use Network.bindSocket com a rede de
 *     DualNetworkManager.cellular antes de conectar (ou bindProcessToNetwork no celular e
 *     socketFactory do Wi-Fi apenas no RTSP).
 *  5. Reconexão RTMP: ver [reconnectLoop]; bitrate adaptativo: ver [adaptBitrate].
 */
class StreamService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var rtmpUrl = ""
    private var wanted = false
    private var bitrate = 4_000_000

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                rtmpUrl = intent.getStringExtra(EXTRA_URL).orEmpty()   // rtmp(s)://servidor/app/CHAVE
                wanted = true
                startForeground(2, notification())
                scope.launch { reconnectLoop() }
            }
            ACTION_STOP -> { wanted = false; stopSelf() }
        }
        return START_NOT_STICKY
    }

    private suspend fun reconnectLoop() {
        var attempt = 0
        while (wanted) {
            val ok = runCatching { connectAndStream() }  // bloqueia enquanto estiver transmitindo
                .onFailure { AppLog.e("RTMP", "Falha/queda na transmissão", it) }.isSuccess
            if (!wanted) break
            attempt = if (ok) 0 else attempt + 1
            val wait = minOf(20_000L, 1000L * (1 shl minOf(attempt, 4)))
            AppLog.w("RTMP", "Reconectando em ${wait}ms")
            delay(wait)
        }
    }

    /** Liga RootEncoder (GenericStream) aqui. Retorna/lança quando a conexão cair. */
    private suspend fun connectAndStream() {
        TODO("Integrar com RootEncoder GenericStream — ver comentário da classe")
    }

    /** Reduz/aumenta bitrate conforme a taxa de envio observada (chame ~1x/s com bytes enviados/s). */
    fun adaptBitrate(sentBps: Long, queueMs: Long): Int {
        bitrate = when {
            queueMs > 1500 -> (bitrate * 0.7).toInt()
            queueMs < 200 && sentBps > bitrate * 0.95 -> (bitrate * 1.1).toInt()
            else -> bitrate
        }.coerceIn(800_000, 8_000_000)
        return bitrate // aplicar com stream.setVideoBitrateOnFly(bitrate)
    }

    private fun notification(): Notification {
        val ch = "stream"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "Transmissão", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, ch).setContentTitle("RoadLive — ao vivo")
            .setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).build()
    }

    override fun onDestroy() { wanted = false; scope.cancel(); super.onDestroy() }
    override fun onBind(i: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "br.roadlive.STREAM_START"
        const val ACTION_STOP = "br.roadlive.STREAM_STOP"
        const val EXTRA_URL = "url"
        fun start(c: Context, url: String) =
            c.startForegroundService(Intent(c, StreamService::class.java).setAction(ACTION_START).putExtra(EXTRA_URL, url))
    }
}
