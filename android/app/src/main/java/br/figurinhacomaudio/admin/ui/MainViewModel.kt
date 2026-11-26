package br.figurinhacomaudio.admin.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.figurinhacomaudio.admin.data.AdminApi
import br.figurinhacomaudio.admin.data.BotConfig
import br.figurinhacomaudio.admin.data.BotStatus
import br.figurinhacomaudio.admin.data.LogLine
import br.figurinhacomaudio.admin.data.Prefs
import br.figurinhacomaudio.admin.data.RecentSticker
import br.figurinhacomaudio.admin.node.NodeService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ServerState { STOPPED, STARTING, RUNNING }

data class UiState(
    val server: ServerState = ServerState.STOPPED,
    val status: BotStatus? = null,
    val recent: List<RecentSticker> = emptyList(),
    val logs: List<LogLine> = emptyList(),
    val config: BotConfig? = null,
    val pairingCode: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val autoStart: Boolean = false
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val api = AdminApi(prefs.adminPort, prefs.adminToken)

    private val _state = MutableStateFlow(UiState(autoStart = prefs.autoStart))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var polling: Job? = null
    /** Até quando consideramos que o servidor ainda está subindo (extração do projeto pode demorar). */
    private var startingUntil = if (prefs.serverEnabled) System.currentTimeMillis() + 30_000 else 0L
    private var lastLogSeq = 0L

    /** Chamado pela Activity: só consulta a API enquanto o app está visível. */
    fun setActive(active: Boolean) {
        polling?.cancel()
        if (!active) return
        polling = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(1500)
            }
        }
    }

    private suspend fun refresh() {
        try {
            val status = api.status()
            val recent = api.recent()
            val newLogs = api.logs(lastLogSeq)
            if (newLogs.isNotEmpty()) lastLogSeq = newLogs.last().seq
            val config = _state.value.config ?: runCatching { api.config() }.getOrNull()
            startingUntil = 0
            _state.update {
                it.copy(
                    server = ServerState.RUNNING,
                    status = status,
                    recent = recent,
                    logs = (it.logs + newLogs).takeLast(300),
                    config = config,
                    pairingCode = if (status.connection == "open") null else it.pairingCode
                )
            }
        } catch (e: Exception) {
            val starting = System.currentTimeMillis() < startingUntil
            _state.update {
                it.copy(
                    server = if (starting) ServerState.STARTING else ServerState.STOPPED,
                    status = null,
                    config = if (starting) it.config else null
                )
            }
            if (!starting) lastLogSeq = 0
        }
    }

    fun startServer() {
        startingUntil = System.currentTimeMillis() + 120_000
        _state.update { it.copy(server = ServerState.STARTING, logs = emptyList()) }
        lastLogSeq = 0
        NodeService.start(getApplication())
    }

    fun stopServer() {
        startingUntil = 0
        NodeService.stop(getApplication())
        _state.update { it.copy(server = ServerState.STOPPED, status = null, config = null, pairingCode = null) }
    }

    fun setAutoStart(value: Boolean) {
        prefs.autoStart = value
        _state.update { it.copy(autoStart = value) }
    }

    fun setPaused(paused: Boolean) = action { api.setPaused(paused) }

    fun requestPairing(number: String) = action {
        val code = api.requestPairing(number)
        _state.update { it.copy(pairingCode = code) }
    }

    fun logout() = action("Sessão desconectada. Um novo QR code será gerado.") { api.logout() }

    fun restart() = action("Reconectando ao WhatsApp…") { api.restart() }

    fun saveConfig(config: BotConfig) = action("Ajustes salvos") {
        val saved = api.saveConfig(config)
        _state.update { it.copy(config = saved) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun action(success: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                block()
                _state.update { it.copy(busy = false, message = success) }
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, message = e.message ?: "Erro") }
            }
        }
    }
}
