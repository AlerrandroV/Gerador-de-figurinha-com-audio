package br.figurinhacomaudio.admin.data

import android.content.Context
import java.security.SecureRandom

/** Preferências locais do app (token do painel, porta, início automático). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("admin", Context.MODE_PRIVATE)

    /** Token aleatório que protege a API do bot. Gerado uma única vez. */
    val adminToken: String
        get() = sp.getString(KEY_TOKEN, null) ?: newToken().also { sp.edit().putString(KEY_TOKEN, it).commit() }

    val adminPort: Int get() = ADMIN_PORT

    var autoStart: Boolean
        get() = sp.getBoolean(KEY_AUTOSTART, false)
        set(value) { sp.edit().putBoolean(KEY_AUTOSTART, value).apply() }

    /** O usuário ligou o servidor (usado para religar após reinício/atualização). */
    var serverEnabled: Boolean
        get() = sp.getBoolean(KEY_ENABLED, false)
        set(value) { sp.edit().putBoolean(KEY_ENABLED, value).commit() }

    private fun newToken(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val ADMIN_PORT = 37811
        private const val KEY_TOKEN = "admin_token"
        private const val KEY_AUTOSTART = "auto_start"
        private const val KEY_ENABLED = "server_enabled"
    }
}
