package br.figurinhacomaudio.admin.node

import android.content.Context
import android.util.Log
import java.io.File
import java.util.zip.ZipInputStream

/** Extrai o código do bot (assets/nodejs-project.zip) quando o app é instalado ou atualizado. */
object NodeProject {
    private const val TAG = "NodeProject"
    private const val ASSET = "nodejs-project.zip"

    fun projectDir(context: Context) = File(context.filesDir, "nodejs-project")

    /** Pasta com dados persistentes do bot (sessão do WhatsApp, ajustes, estatísticas). */
    fun dataDir(context: Context) = File(context.filesDir, "bot").apply { mkdirs() }

    fun prepare(context: Context, log: (String) -> Unit = {}): File {
        val dir = projectDir(context)
        val marker = File(dir, ".installed")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val stamp = "${info.longVersionCode}-${info.lastUpdateTime}"
        if (marker.exists() && marker.readText() == stamp) return dir

        Log.i(TAG, "Extraindo o projeto Node.js ($stamp)")
        log("Extraindo o código do bot (primeira execução desta versão)…")
        var count = 0
        dir.deleteRecursively()
        dir.mkdirs()
        val root = dir.canonicalPath + File.separator
        context.assets.open(ASSET).use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(dir, entry.name)
                    // protege contra entradas "../" no zip
                    if (!out.canonicalPath.startsWith(root)) continue
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                        count++
                    }
                }
            }
        }
        marker.writeText(stamp)
        log("$count arquivos extraídos")
        return dir
    }
}
