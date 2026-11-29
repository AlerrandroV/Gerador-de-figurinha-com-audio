package br.figurinhacomaudio.admin.data

import org.json.JSONObject

data class Stats(
    val total: Int = 0,
    val withAudio: Int = 0,
    val animated: Int = 0,
    val static: Int = 0,
    val errors: Int = 0
)

data class BotStatus(
    /** connecting | qr | open | closed */
    val connection: String,
    val qr: String?,
    val pairingCode: String?,
    val phone: String?,
    val name: String?,
    val paused: Boolean,
    val uptimeSeconds: Long,
    val nodeVersion: String,
    val stats: Stats
)

data class RecentSticker(
    val ts: Long,
    val chat: String,
    val group: Boolean,
    val kind: String,
    val animated: Boolean,
    /** none | own | custom */
    val audio: String,
    val ok: Boolean
)

data class LogLine(val seq: Long, val ts: Long, val level: String, val msg: String)

/** Ajustes editáveis do bot (espelha EDITABLE em src/config.js). */
data class BotConfig(
    val prefix: String = "!",
    val allowGroups: Boolean = true,
    val onlyMe: Boolean = false,
    val maxVideoSeconds: Int = 10,
    val maxAudioSeconds: Int = 10,
    val maxWebpKb: Int = 500,
    val fit: String = "contain",
    val audioBitrate: String = "48k",
    val audioPtt: Boolean = false,
    val soundStickerFormat: String = "wrapped",
    val packName: String = "",
    val packAuthor: String = "",
    val sessionMinutes: Int = 5
) {
    fun toJson(): JSONObject = JSONObject()
        .put("prefix", prefix)
        .put("allowGroups", allowGroups)
        .put("onlyMe", onlyMe)
        .put("maxVideoSeconds", maxVideoSeconds)
        .put("maxAudioSeconds", maxAudioSeconds)
        .put("maxWebpKb", maxWebpKb)
        .put("fit", fit)
        .put("audioBitrate", audioBitrate)
        .put("audioPtt", audioPtt)
        .put("soundStickerFormat", soundStickerFormat)
        .put("packName", packName)
        .put("packAuthor", packAuthor)
        .put("sessionMinutes", sessionMinutes)

    companion object {
        fun fromJson(o: JSONObject) = BotConfig(
            prefix = o.optString("prefix", "!"),
            allowGroups = o.optBoolean("allowGroups", true),
            onlyMe = o.optBoolean("onlyMe", false),
            maxVideoSeconds = o.optInt("maxVideoSeconds", 10),
            maxAudioSeconds = o.optInt("maxAudioSeconds", 10),
            maxWebpKb = o.optInt("maxWebpKb", 500),
            fit = o.optString("fit", "contain"),
            audioBitrate = o.optString("audioBitrate", "48k"),
            audioPtt = o.optBoolean("audioPtt", false),
            soundStickerFormat = o.optString("soundStickerFormat", "wrapped"),
            packName = o.optString("packName"),
            packAuthor = o.optString("packAuthor"),
            sessionMinutes = o.optInt("sessionMinutes", 5)
        )
    }
}
