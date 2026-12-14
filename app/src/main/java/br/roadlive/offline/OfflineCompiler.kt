package br.roadlive.offline

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import br.roadlive.audio.AudioProfile
import br.roadlive.diagnostics.AppLog
import br.roadlive.hud.*
import br.roadlive.location.TelemetrySample
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Pipeline offline:
 *  1) ordena clipes por nome/metadado (DDPAI nomeia por data/hora) e concatena sem perdas (concat demuxer)
 *  2) lê o log da viagem (.jsonl gravado pelo TelemetryService — dados reais)
 *  3) para cada segundo gera um PNG transparente com o HUD (mapa, barra de endereço, velocímetro, QR Pix)
 *  4) aplica os PNGs com `overlay` + `enable='between(t,a,b)'` via image2 demuxer (-framerate 1)
 *  5) aplica o perfil de áudio e exporta H.264/AAC em .mp4
 *
 * Pontos de atenção:
 *  - Concat sem perdas exige clipes com o MESMO codec/resolução/fps (ok para uma mesma dashcam).
 *  - Alinhar clipes ao log: o início do vídeo unificado = timestamp de criação do 1º clipe. Se a
 *    câmera não tiver relógio sincronizado, o usuário pode informar um deslocamento (offsetMs).
 *  - Se não houver amostra do log para um segundo, NÃO se desenha HUD de localização naquele segundo.
 */
class OfflineCompiler(private val ctx: Context) {

    data class Request(
        val clipsDir: Uri,
        val tripLog: File,
        val layout: HudLayout,
        val audio: AudioProfile,
        val outFile: File,
        val videoStartEpochMs: Long,          // início real do 1º clipe
        val offsetMs: Long = 0L,
        val width: Int = 1920, val height: Int = 1080, val fps: Int = 30,
        val pixPayload: String? = null,       // "Pix Copia e Cola" para o QR
        val bitrateMbps: Int = 12,            // 1080p30 ≈ 8–12 Mbps; 2K60 ≈ 16–20 Mbps
    )

    suspend fun compile(r: Request, onProgress: (Float) -> Unit): Result<File> = withContext(Dispatchers.IO) {
        val work = File(ctx.cacheDir, "render_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            // 1) clipes -> arquivo de lista
            val clips = DocumentFile.fromTreeUri(ctx, r.clipsDir)!!.listFiles()
                .filter { it.isFile && (it.name ?: "").lowercase().let { n -> n.endsWith(".mp4") || n.endsWith(".ts") || n.endsWith(".mov") } }
                .sortedBy { it.name }                                 // nomes com data/hora ordenam cronologicamente
            require(clips.isNotEmpty()) { "Nenhum clipe de vídeo encontrado na pasta." }

            val local = clips.mapIndexed { i, d ->                    // copia p/ cache: FFmpeg não lê content:// de forma confiável
                File(work, "c%04d.%s".format(i, d.name!!.substringAfterLast('.'))).also { f ->
                    // Antes: f.outputStream() nunca era fechado → clipe copiado pela metade/corrompido.
                    ctx.contentResolver.openInputStream(d.uri)!!.use { input ->
                        f.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            val list = File(work, "list.txt").apply {
                writeText(local.joinToString("\n") { "file '${it.absolutePath}'" })
            }
            val merged = File(work, "merged.mp4")
            run("-y -f concat -safe 0 -i ${q(list)} -c copy ${q(merged)}", "concat")
            onProgress(0.15f)

            val durationSec = Ffmpeg.durationSec(merged)
            val channels = Ffmpeg.audioChannels(merged)

            // 2) log real da viagem
            val samples = r.tripLog.readLines().filter { it.isNotBlank() }
                .map { Json { ignoreUnknownKeys = true }.decodeFromString<TelemetrySample>(it) }
            val bySecond = samples.associateBy { (it.timestamp - r.videoStartEpochMs - r.offsetMs) / 1000 }

            // 3) PNGs do HUD (1/s)
            val frames = File(work, "hud").apply { mkdirs() }
            val renderer = HudBitmapRenderer(r.layout, r.width, r.height, r.pixPayload)
            val total = durationSec.toInt()
            for (s in 0 until total) {
                ensureActive()
                renderer.render(bySecond[s.toLong()], s).let { bmp ->
                    File(frames, "h%06d.png".format(s)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bmp.recycle()
                }
                if (s % 10 == 0) onProgress(0.15f + 0.35f * s / total)
            }

            // 4+5) overlay + áudio + export
            val af = r.audio.filter(channels)
            val audioArgs = when (r.audio) {
                AudioProfile.MUTE -> "-an"
                AudioProfile.ORIGINAL -> "-c:a aac -b:a 160k"
                AudioProfile.ROAD_SOUND -> "-af \"$af\" -c:a aac -b:a 160k"
            }
            val cmd = buildString {
                append("-y -i ${q(merged)} -framerate 1 -i ${q(File(frames, "h%06d.png"))} ")
                append("-filter_complex \"[0:v]scale=${r.width}:${r.height},setsar=1[bg];")
                append("[1:v]format=rgba,fps=${r.fps},scale=${r.width}:${r.height}[hud];")
                append("[bg][hud]overlay=0:0:eof_action=pass[v]\" ")
                // Sem libx264 no build LGPL: H.264 pelo encoder de hardware do aparelho.
                // Bitrate fixo (o MediaCodec não aceita CRF).
                append("-map \"[v]\" -map 0:a? -c:v h264_mediacodec -b:v ${r.bitrateMbps}M -pix_fmt nv12 -r ${r.fps} ")
                append("$audioArgs -movflags +faststart ${q(r.outFile)}")
            }
            run(cmd, "render") { ms ->
                onProgress(0.5f + 0.5f * (ms / 1000f / durationSec.toFloat()).coerceIn(0f, 1f))
            }
            onProgress(1f)
            Result.success(r.outFile)
        } catch (e: Throwable) {
            AppLog.e("OFFLINE", "Falha ao compilar viagem", e)
            Result.failure(e)
        } finally {
            work.deleteRecursively()
        }
    }

    // ---- FFmpeg helpers -------------------------------------------------------------------------

    /** Roda um comando; lança exceção com o log do FFmpeg se falhar. */
    private suspend fun run(cmd: String, tag: String, onProgressMs: ((Long) -> Unit)? = null) {
        AppLog.i("FFMPEG", "[$tag] ffmpeg $cmd")
        val res = Ffmpeg.execute(cmd, onProgressMs)
        if (!res.ok) {
            AppLog.e("FFMPEG", "[$tag] código=${res.code}\n${res.log}")
            throw IllegalStateException("FFmpeg [$tag] falhou (código ${res.code})")
        }
    }

    private fun q(f: File) = "\"${f.absolutePath}\""
}

/**
 * Desenha o HUD (transparente) para UM segundo. Usa o mesmo [HudLayout] normalizado do editor.
 * O mapa offline: renderizado com MapLibre snapshotter em produção; aqui desenhamos o trajeto
 * real acumulado (polilinha das posições do log) + ponto atual, sem tiles — é leve e determinístico.
 */
class HudBitmapRenderer(
    private val layout: HudLayout, private val W: Int, private val H: Int, private val pix: String?,
) {
    private val track = ArrayList<Pair<Double, Double>>()
    private val qr: Bitmap? by lazy { pix?.let { QrUtil.encode(it, 512) } }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun render(s: TelemetrySample?, second: Int): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (s != null && s.hasFix) track += s.lat to s.lon
        for (w in layout.widgets.filter { it.enabled }) {
            val rect = RectF(w.x * W, w.y * H, (w.x + w.w) * W, (w.y + w.h) * H)
            when (w.type) {
                WidgetType.ADDRESS_BAR -> if (s?.hasFix == true) {
                    box(c, rect, w)
                    text(c, listOf(s.street, s.district, s.city).filter { it.isNotBlank() }.joinToString(" • "), rect, 34f)
                } else { box(c, rect, w); text(c, "Sinal GPS fraco/perdido", rect, 34f) }
                WidgetType.SPEEDOMETER -> if (s?.hasFix == true) {
                    box(c, rect, w); text(c, "%d km/h".format(s.speedKmh.toInt()), rect, 56f)
                }
                WidgetType.PIX_QR -> qr?.let { b ->
                    box(c, rect, w)
                    c.drawBitmap(b, null, RectF(rect.left + 8, rect.top + 8, rect.right - 8, rect.bottom - 56), null)
                    if (w.text.isNotBlank()) text(c, w.text, RectF(rect.left, rect.bottom - 52, rect.right, rect.bottom), 28f)
                }
                WidgetType.MAP -> drawTrack(c, rect, w)
                else -> {} // Alertas Pix aparecem pelos eventos do log (ver abaixo); chat não existe offline
            }
        }
        // Alertas Pix gravados no log aparecem por 8 s a partir do evento.
        val alert = layout.widgets.firstOrNull { it.type == WidgetType.PIX_ALERT && it.enabled }
        if (alert != null && s != null) s.pixEvents.firstOrNull()?.let { e ->
            val rect = RectF(alert.x * W, alert.y * H, (alert.x + alert.w) * W, (alert.y + alert.h) * H)
            box(c, rect, alert); text(c, "${e.donor} • ${e.amount}\n${e.message}", rect, 32f)
        }
        return bmp
    }

    private fun box(c: Canvas, r: RectF, w: HudWidget) {
        paint.style = Paint.Style.FILL; paint.color = Color.argb((w.bgAlpha * 255).toInt(), 0, 0, 0)
        if (w.shape == WidgetShape.ROUND) c.drawOval(r, paint) else c.drawRoundRect(r, 16f, 16f, paint)
    }

    private fun text(c: Canvas, t: String, r: RectF, size: Float) {
        paint.color = Color.WHITE; paint.textSize = size; paint.textAlign = Paint.Align.CENTER
        val lines = t.split("\n")
        var y = r.centerY() - (lines.size - 1) * size * 0.6f + size * 0.35f
        lines.forEach { c.drawText(it, r.centerX(), y, paint); y += size * 1.2f }
    }

    private fun drawTrack(c: Canvas, r: RectF, w: HudWidget) {
        if (track.size < 2) return
        box(c, r, w)
        val minLat = track.minOf { it.first }; val maxLat = track.maxOf { it.first }
        val minLon = track.minOf { it.second }; val maxLon = track.maxOf { it.second }
        val pad = 14f
        val sx = (r.width() - 2 * pad) / (maxLon - minLon).coerceAtLeast(1e-6)
        val sy = (r.height() - 2 * pad) / (maxLat - minLat).coerceAtLeast(1e-6)
        val k = minOf(sx, sy)
        fun px(p: Pair<Double, Double>) = (r.left + pad + (p.second - minLon) * k).toFloat() to (r.bottom - pad - (p.first - minLat) * k).toFloat()
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f; paint.color = Color.CYAN
        val path = Path(); track.forEachIndexed { i, p -> val (x, y) = px(p); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        c.drawPath(path, paint)
        val (cx, cy) = px(track.last()); paint.style = Paint.Style.FILL; paint.color = Color.RED; c.drawCircle(cx, cy, 9f, paint)
    }
}
