package br.figurinhacomaudio.admin.node

import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Expõe o FFmpegKit para o Node.js por um socket local.
 * Protocolo (uma linha JSON por conexão): {token, tool, args} -> {code, log}.
 */
class FfmpegBridge(private val token: String, private val onError: (String, Throwable?) -> Unit = { _, _ -> }) {
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort

    fun start() {
        thread(name = "ffmpeg-bridge", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: Exception) { break }
                thread(name = "ffmpeg-job", isDaemon = true) { handle(socket) }
            }
        }
    }

    private fun handle(socket: Socket) = socket.use {
        val response = try {
            val req = JSONObject(it.getInputStream().bufferedReader().readLine() ?: "{}")
            if (req.optString("token") != token) {
                JSONObject().put("code", 401).put("log", "token inválido")
            } else {
                val json = req.getJSONArray("args")
                val args = Array(json.length()) { i -> json.getString(i) }
                val session = when (req.optString("tool")) {
                    "ffprobe" -> FFprobeKit.executeWithArguments(args)
                    "ffmpeg" -> FFmpegKit.executeWithArguments(args)
                    else -> null
                }
                if (session == null) {
                    JSONObject().put("code", 400).put("log", "ferramenta desconhecida")
                } else {
                    val code = session.returnCode?.value ?: -1
                    val log = if (code == 0) "" else (session.output ?: "").takeLast(4000)
                    JSONObject().put("code", code).put("log", log)
                }
            }
        } catch (e: Exception) {
            Log.e("FfmpegBridge", "falha", e)
            onError("Falha ao executar o FFmpeg", e)
            JSONObject().put("code", -1).put("log", e.message ?: "erro")
        }
        it.getOutputStream().apply {
            write((response.toString() + "\n").toByteArray())
            flush()
        }
    }

    fun stop() = runCatching { server.close() }
}
