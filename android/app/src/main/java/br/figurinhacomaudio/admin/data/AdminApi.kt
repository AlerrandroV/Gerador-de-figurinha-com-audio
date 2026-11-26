package br.figurinhacomaudio.admin.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(message: String) : IOException(message)

/** Cliente da API de administração do bot (src/admin.js), em 127.0.0.1. */
class AdminApi(private val port: Int, private val token: String) {

    private suspend fun call(method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 4000): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 1500
                conn.readTimeout = timeoutMs
                conn.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
                val json = JSONObject(text.ifBlank { "{}" })
                if (code !in 200..299) throw ApiException(json.optString("error", "Erro $code"))
                json
            } finally {
                conn.disconnect()
            }
        }

    suspend fun status(): BotStatus {
        val o = call("GET", "/api/status")
        val me = o.optJSONObject("me")
        val s = o.optJSONObject("stats") ?: JSONObject()
        return BotStatus(
            connection = o.optString("connection", "connecting"),
            qr = o.optString("qr").takeIf { it.isNotBlank() && it != "null" },
            pairingCode = o.optString("pairingCode").takeIf { it.isNotBlank() && it != "null" },
            phone = me?.optString("id")?.takeIf { it.isNotBlank() && it != "null" },
            name = me?.optString("name")?.takeIf { it.isNotBlank() && it != "null" },
            paused = o.optBoolean("paused"),
            uptimeSeconds = o.optLong("uptimeSeconds"),
            nodeVersion = o.optString("nodeVersion"),
            stats = Stats(
                total = s.optInt("total"),
                withAudio = s.optInt("withAudio"),
                animated = s.optInt("animated"),
                static = s.optInt("static"),
                errors = s.optInt("errors")
            )
        )
    }

    suspend fun recent(): List<RecentSticker> {
        val items = call("GET", "/api/recent").getJSONArray("items")
        return List(items.length()) { i ->
            val o = items.getJSONObject(i)
            RecentSticker(
                ts = o.optLong("ts"),
                chat = o.optString("chat"),
                group = o.optBoolean("group"),
                kind = o.optString("kind"),
                animated = o.optBoolean("animated"),
                audio = o.optString("audio", "none"),
                ok = o.optBoolean("ok", true)
            )
        }
    }

    suspend fun logs(after: Long): List<LogLine> {
        val items = call("GET", "/api/logs?after=$after").getJSONArray("items")
        return List(items.length()) { i ->
            val o = items.getJSONObject(i)
            LogLine(o.optLong("seq"), o.optLong("ts"), o.optString("level"), o.optString("msg"))
        }
    }

    suspend fun config(): BotConfig = BotConfig.fromJson(call("GET", "/api/config").getJSONObject("values"))

    suspend fun saveConfig(config: BotConfig): BotConfig =
        BotConfig.fromJson(call("PUT", "/api/config", config.toJson()).getJSONObject("values"))

    suspend fun setPaused(paused: Boolean) {
        call("POST", "/api/pause", JSONObject().put("paused", paused))
    }

    suspend fun requestPairing(number: String): String =
        call("POST", "/api/pairing", JSONObject().put("number", number), timeoutMs = 20000).getString("code")

    suspend fun logout() {
        call("POST", "/api/logout", JSONObject(), timeoutMs = 15000)
    }

    suspend fun restart() {
        call("POST", "/api/restart", JSONObject())
    }
}
