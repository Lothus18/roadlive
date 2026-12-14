package br.roadlive.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Logger estruturado + captura global de crashes.
 * Arquivo: files/logs/roadlive.log (rotaciona em 2 MB, mantém 3). Formato:
 *   2026-12-14 12:58:03.123 [E] RTSP: Queda do stream (...)
 */
object AppLog {
    private lateinit var dir: File
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private const val MAX = 2_000_000L
    private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        dir = File(ctx.filesDir, "logs").apply { mkdirs() }
        i("APP", "Iniciado — Android ${Build.VERSION.RELEASE} (${Build.MODEL})")

        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { e("CRASH", "Exceção não tratada na thread ${thread.name}", throwable) }
            old?.uncaughtException(thread, throwable)
        }
    }

    fun i(tag: String, msg: String) = write("I", tag, msg, null)
    fun w(tag: String, msg: String) = write("W", tag, msg, null)
    fun e(tag: String, msg: String, t: Throwable? = null) = write("E", tag, msg, t)

    @Synchronized
    private fun write(level: String, tag: String, msg: String, t: Throwable?) {
        Log.println(when (level) { "E" -> Log.ERROR; "W" -> Log.WARN; else -> Log.INFO }, tag, msg)
        if (!::dir.isInitialized) return
        runCatching {
            val f = File(dir, "roadlive.log")
            if (f.length() > MAX) rotate()
            f.appendText("${fmt.format(Date())} [$level] $tag: $msg\n" +
                (t?.let { Log.getStackTraceString(it) + "\n" } ?: ""))
        }
    }

    private fun rotate() {
        for (n in 2 downTo 1) File(dir, "roadlive.log.$n").takeIf { it.exists() }?.renameTo(File(dir, "roadlive.log.${n + 1}"))
        File(dir, "roadlive.log").renameTo(File(dir, "roadlive.log.1"))
        File(dir, "roadlive.log.3").delete().let { }
    }

    /** Texto para a tela "Diagnóstico e Registro de Erros", com tradução para linguagem clara. */
    fun readFriendly(maxLines: Int = 400): List<String> {
        val f = File(dir, "roadlive.log"); if (!f.exists()) return emptyList()
        return f.readLines().takeLast(maxLines).map(::explain).reversed()
    }

    private fun explain(line: String): String = when {
        "RTSP" in line && "[E]" in line -> "$line\n   ↳ A câmera parou de enviar vídeo. Confira se o celular ainda está no Wi-Fi da dashcam."
        "RTMP" in line && "[E]" in line -> "$line\n   ↳ Falha ao enviar para a plataforma. Verifique sinal 4G/5G e a chave de transmissão."
        "GPS" in line && "[W]" in line -> "$line\n   ↳ Sinal de GPS fraco. Em túneis ou garagens isso é normal."
        "FFMPEG" in line && "[E]" in line -> "$line\n   ↳ Erro ao processar vídeo. Exporte o log e envie para análise."
        else -> line
    }

    /** Exporta .txt ou .zip em cache/ e devolve o arquivo para compartilhar via FileProvider. */
    fun export(zip: Boolean): File {
        val out = File(appCtx!!.cacheDir, if (zip) "roadlive_logs.zip" else "roadlive_logs.txt")
        val files = dir.listFiles()!!.sortedBy { it.name }
        if (zip) ZipOutputStream(out.outputStream()).use { z ->
            files.forEach { f -> z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        } else out.writeText(files.joinToString("\n") { it.readText() })
        return out
    }
}
