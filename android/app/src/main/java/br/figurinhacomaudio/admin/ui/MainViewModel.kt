package br.figurinhacomaudio.admin.ui

import android.app.ActivityManager
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.figurinhacomaudio.admin.data.AdminApi
import br.figurinhacomaudio.admin.data.BotConfig
import br.figurinhacomaudio.admin.data.BotStatus
import br.figurinhacomaudio.admin.data.LogEntry
import br.figurinhacomaudio.admin.data.LogStore
import br.figurinhacomaudio.admin.data.parseLogLine
import br.figurinhacomaudio.admin.data.Prefs
import br.figurinhacomaudio.admin.data.RecentSticker
import br.figurinhacomaudio.admin.node.NodeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ServerState { STOPPED, STARTING, RUNNING }

data class UiState(
    val server: ServerState = ServerState.STOPPED,
    val status: BotStatus? = null,
    val recent: List<RecentSticker> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val logcat: List<String>? = null,
    /** Motivo da última falha do servidor (mostrado no painel) */
    val failure: String? = null,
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
    /** O processo ":node" já foi visto rodando nesta tentativa de início */
    private var sawProcess = false
    private var slowWarned = false
    private var startRequestedAt = 0L
    private var wasRunning = false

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
        refreshLogs()
        val alive = nodeProcessAlive()
        if (alive) sawProcess = true
        try {
            val status = api.status()
            val recent = api.recent()
            val config = _state.value.config ?: runCatching { api.config() }.getOrNull()
            startingUntil = 0
            startRequestedAt = 0
            wasRunning = true
            _state.update {
                it.copy(
                    server = ServerState.RUNNING,
                    status = status,
                    recent = recent,
                    config = config,
                    failure = null,
                    pairingCode = if (status.connection == "open") null else it.pairingCode
                )
            }
        } catch (e: Exception) {
            val now = System.currentTimeMillis()
            val starting = now < startingUntil || (alive && startRequestedAt > 0)
            val failure = when {
                // estava rodando e o processo sumiu
                wasRunning && !alive -> "O servidor parou inesperadamente."
                // o processo subiu e morreu durante a inicialização
                starting && sawProcess && !alive -> "O servidor encerrou durante a inicialização."
                // nem chegou a criar o processo
                starting && !sawProcess && startRequestedAt > 0 && now - startRequestedAt > 30_000 ->
                    "O serviço do servidor não iniciou."
                else -> null
            }
            // Demorando mas o processo segue vivo: avisa sem derrubar (celulares lentos
            // podem levar minutos na primeira execução, extraindo e carregando o bot).
            if (failure == null && alive && startRequestedAt > 0 && now - startRequestedAt > START_TIMEOUT_MS && !slowWarned) {
                slowWarned = true
                LogStore.append(getApplication(), "app", "O bot ainda não respondeu após ${START_TIMEOUT_MS / 1000} s; seguindo em espera.")
                _state.update { it.copy(message = "O bot está demorando para iniciar. Acompanhe na aba Logs.") }
            }
            if (failure != null) {
                fail(failure)
                return
            }
            _state.update {
                it.copy(
                    server = if (starting || alive) ServerState.STARTING else ServerState.STOPPED,
                    status = null,
                    config = if (starting) it.config else null
                )
            }
        }
    }

    private fun fail(message: String) {
        val app = getApplication<Application>()
        LogStore.error(app, "app", "$message Veja as linhas acima para o motivo.")
        startingUntil = 0
        startRequestedAt = 0
        sawProcess = false
        wasRunning = false
        NodeService.stop(app)
        _state.update {
            it.copy(server = ServerState.STOPPED, status = null, config = null, failure = message)
        }
    }

    private suspend fun refreshLogs() {
        val lines = withContext(Dispatchers.IO) { LogStore.tail(getApplication()).takeLast(1000).map(::parseLogLine) }
        _state.update { it.copy(logs = lines) }
    }

    private fun nodeProcessAlive(): Boolean {
        if (br.figurinhacomaudio.admin.BuildConfig.SAME_PROCESS) return true
        val app = getApplication<Application>()
        val am = app.getSystemService(ActivityManager::class.java)
        return am.runningAppProcesses?.any { it.processName == "${app.packageName}:node" } == true
    }

    fun loadLogcat() {
        viewModelScope.launch {
            val lines = withContext(Dispatchers.IO) { LogStore.logcat() }
            _state.update { it.copy(logcat = lines) }
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { LogStore.clear(getApplication()) }
            _state.update { it.copy(logs = emptyList(), logcat = null) }
        }
    }

    /** Texto para compartilhar: informações do aparelho + últimas linhas do log. */
    suspend fun logsForSharing(includeLogcat: Boolean): String = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        buildString {
            appendLine(LogStore.deviceInfo(app))
            appendLine()
            LogStore.tail(app, 128 * 1024).forEach(::appendLine)
            if (includeLogcat) {
                appendLine()
                appendLine("──────── logcat ────────")
                LogStore.logcat().takeLast(1500).forEach(::appendLine)
            }
        }
    }

    fun startServer() {
        val app = getApplication<Application>()
        startingUntil = System.currentTimeMillis() + START_TIMEOUT_MS
        startRequestedAt = System.currentTimeMillis()
        sawProcess = false
        wasRunning = false
        slowWarned = false
        LogStore.append(app, "app", "Ligar servidor solicitado")
        _state.update { it.copy(server = ServerState.STARTING, failure = null) }
        try {
            NodeService.start(app)
        } catch (e: Exception) {
            LogStore.error(app, "app", "Não foi possível iniciar o serviço", e)
            fail("Não foi possível iniciar o serviço: ${e.message}")
        }
    }

    fun stopServer() {
        startingUntil = 0
        startRequestedAt = 0
        wasRunning = false
        LogStore.append(getApplication(), "app", "Desligar servidor solicitado")
        NodeService.stop(getApplication())
        _state.update { it.copy(server = ServerState.STOPPED, status = null, config = null, pairingCode = null, failure = null) }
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

    private companion object {
        const val START_TIMEOUT_MS = 120_000L
    }
}
