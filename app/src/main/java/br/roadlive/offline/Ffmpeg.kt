package br.roadlive.offline

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.Statistics
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/**
 * ÚNICO ponto de contato com a API do FFmpeg. Se o fork usado (dev.ffmpegkit-maintained:ffmpeg)
 * usar outro pacote Kotlin, ajuste SOMENTE os imports acima e o corpo destas funções.
 *
 * Build: LGPL-3.0, arm64-v8a, sem libx264 → H.264 vem do encoder por hardware `h264_mediacodec`.
 */
object Ffmpeg {

    data class Result(val ok: Boolean, val code: Int, val log: String)

    /** Executa um comando FFmpeg e suspende até terminar. [onStats] recebe o tempo processado em ms. */
    suspend fun execute(cmd: String, onStats: ((Long) -> Unit)? = null): Result =
        suspendCancellableCoroutine { cont ->
            val session = FFmpegKit.executeAsync(cmd,
                { s ->
                    val ok = ReturnCode.isSuccess(s.returnCode)
                    cont.resume(Result(ok, s.returnCode.value, s.allLogsAsString.takeLast(4000)))
                },
                null,
                { st: Statistics -> onStats?.invoke(st.time.toLong()) })
            cont.invokeOnCancellation { FFmpegKit.cancel(session.sessionId) }
        }

    fun durationSec(f: File): Double =
        FFprobeKit.getMediaInformation(f.absolutePath).mediaInformation?.duration?.toDoubleOrNull() ?: 0.0

    fun audioChannels(f: File): Int =
        FFprobeKit.getMediaInformation(f.absolutePath).mediaInformation?.streams
            ?.firstOrNull { it.type == "audio" }?.getNumberProperty("channels")?.toInt() ?: 0
}
