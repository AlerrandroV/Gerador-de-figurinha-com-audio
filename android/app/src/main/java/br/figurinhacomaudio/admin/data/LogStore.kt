package br.figurinhacomaudio.admin.data

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Log do servidor em arquivo, escrito pelo app (Kotlin) e pelo Node.js (via JNI).
 * Fica disponível mesmo quando o Node não sobe, que é quando mais precisamos dele.
 */
object LogStore {
    private const val MAX_BYTES = 1_000_000L
    private val stamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())

    fun file(context: Context): File = File(context.filesDir, "logs/servidor.log").apply { parentFile?.mkdirs() }

    @Synchronized
    fun append(context: Context, source: String, message: String) {
        val f = file(context)
        if (f.length() > MAX_BYTES) {
            val old = File(f.parentFile, "servidor.1.log")
            old.delete()
            f.renameTo(old)
        }
        val text = message.lines().joinToString("\n") { "${stamp.format(Date())} [$source] $it" }
        f.appendText(text + "\n")
    }

    fun error(context: Context, source: String, message: String, t: Throwable? = null) {
        append(context, "$source:erro", message + (t?.let { "\n" + it.stackTraceToString() } ?: ""))
    }

    /** Últimas linhas do arquivo (lê só o final, para não carregar tudo). */
    fun tail(context: Context, maxBytes: Int = 256 * 1024): List<String> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        RandomAccessFile(f, "r").use { raf ->
            val start = (raf.length() - maxBytes).coerceAtLeast(0)
            raf.seek(start)
            val bytes = ByteArray((raf.length() - start).toInt())
            raf.readFully(bytes)
            val lines = String(bytes).lines()
            return (if (start > 0) lines.drop(1) else lines).filter { it.isNotBlank() }
        }
    }

    fun clear(context: Context) {
        file(context).writeText("")
        File(file(context).parentFile, "servidor.1.log").delete()
    }

    /** Tamanho de página da memória do kernel (4096 ou 16384). */
    fun pageSize(): Long = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)

    /** Informações do aparelho, úteis para diagnosticar problemas. */
    fun deviceInfo(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return "App ${info.versionName} (${info.longVersionCode}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · ABI ${Build.SUPPORTED_ABIS.joinToString(",")} · página ${pageSize() / 1024} KB"
    }

    /** Logcat do próprio app (o Android só deixa ler as linhas do mesmo uid). */
    fun logcat(): List<String> = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "3000").redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readLines().also { p.waitFor() }
    }.getOrElse { listOf("Não foi possível ler o logcat: ${it.message}") }
}

/** Linha de log já interpretada para exibição. */
data class LogEntry(val time: String, val source: String, val level: String, val message: String)

private val LINE = Regex("""^(\d\d/\d\d \d\d:\d\d:\d\d) \[([^\]]+)] (.*)$""")
private val LEVELS = mapOf(10 to "trace", 20 to "debug", 30 to "info", 40 to "warn", 50 to "error", 60 to "fatal")

/** Converte uma linha do arquivo. Linhas JSON do pino (bot) viram texto legível. */
fun parseLogLine(raw: String): LogEntry {
    val m = LINE.find(raw) ?: return LogEntry("", "", "info", raw)
    val (time, source, rest) = m.destructured
    var level = when {
        source.endsWith(":erro") || source == "node:err" -> "error"
        else -> "info"
    }
    var message = rest
    if (rest.startsWith("{")) {
        runCatching {
            val o = JSONObject(rest)
            level = LEVELS[o.optInt("level", 30)] ?: level
            val err = o.optJSONObject("err")?.let { e ->
                listOfNotNull(e.optString("stack").takeIf { it.isNotBlank() }, e.optString("message").takeIf { it.isNotBlank() })
                    .firstOrNull()?.let { ": $it" }
            } ?: ""
            message = o.optString("msg") + err
        }
    }
    return LogEntry(time, source, level, message)
}
