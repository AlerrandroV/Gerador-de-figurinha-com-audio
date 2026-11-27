package br.figurinhacomaudio.admin.node

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import br.figurinhacomaudio.admin.R
import br.figurinhacomaudio.admin.data.LogStore
import br.figurinhacomaudio.admin.data.Prefs
import br.figurinhacomaudio.admin.ui.MainActivity
import java.io.File
import java.security.SecureRandom

/**
 * Serviço em primeiro plano que roda o bot (Node.js + FFmpeg) no próprio celular.
 * Fica em um processo separado (":node"): o Node não pode ser parado e iniciado
 * de novo no mesmo processo, então parar o serviço encerra esse processo.
 */
class NodeService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var bridge: FfmpegBridge? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LogStore.append(this, "serviço", "Processo do servidor criado (pid ${Process.myPid()})")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { LogStore.error(this, "serviço", "Erro não tratado na thread ${t.name}", e) }
            previous?.uncaughtException(t, e)
        }
        createChannel()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs(this).serverEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_STICKY
        started = true
        LogStore.append(this, "serviço", "──────── Iniciando servidor ────────")
        LogStore.append(this, "serviço", LogStore.deviceInfo(this))
        if (intent == null) LogStore.append(this, "serviço", "Reiniciado pelo sistema (START_STICKY)")

        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Figurinhas::Bot")
            .apply { setReferenceCounted(false); acquire() }

        val prefs = Prefs(this)
        val bridgeToken = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val ffmpeg = try {
            FfmpegBridge(bridgeToken) { msg, e -> LogStore.error(this, "ffmpeg", msg, e) }.also { it.start() }
        } catch (t: Throwable) {
            LogStore.error(this, "serviço", "Falha ao abrir a ponte do FFmpeg", t)
            stopSelf()
            return START_NOT_STICKY
        }
        bridge = ffmpeg
        LogStore.append(this, "serviço", "Ponte do FFmpeg na porta ${ffmpeg.port}")

        Thread(null, {
            try {
                val t0 = System.currentTimeMillis()
                val project = NodeProject.prepare(this) { LogStore.append(this, "serviço", it) }
                LogStore.append(this, "serviço", "Projeto pronto em ${System.currentTimeMillis() - t0} ms: $project")
                val data = NodeProject.dataDir(this)
                val tmp = File(cacheDir, "bot-tmp").apply { mkdirs() }
                val env = arrayOf(
                    "AUTH_DIR=${File(data, "auth").absolutePath}",
                    "SETTINGS_FILE=${File(data, "settings.json").absolutePath}",
                    "TMP_DIR=${tmp.absolutePath}",
                    "TMPDIR=${tmp.absolutePath}",
                    "HOME=${data.absolutePath}",
                    "ADMIN_PORT=${prefs.adminPort}",
                    "ADMIN_HOST=127.0.0.1",
                    "ADMIN_TOKEN=${prefs.adminToken}",
                    "FFMPEG_BRIDGE_PORT=${ffmpeg.port}",
                    "FFMPEG_BRIDGE_TOKEN=$bridgeToken",
                    "OPUS_ENCODER=opus",
                    "LOG_LEVEL=info"
                )
                val entry = File(project, "src/android.js")
                if (!entry.exists()) error("Arquivo de entrada não encontrado: $entry")

                LogStore.append(this, "serviço", "Carregando o Node.js nativo (libnode.so)…")
                val bridgeLoaded = try {
                    NodeBridge
                } catch (e: Throwable) {
                    val hint = if (LogStore.pageSize() > 4096) {
                        "\nEste aparelho usa páginas de memória de ${LogStore.pageSize() / 1024} KB e o libnode.so " +
                            "do nodejs-mobile 18 só suporta 4 KB."
                    } else ""
                    throw IllegalStateException("Não foi possível carregar o Node.js nativo: ${(e.cause ?: e).message}$hint", e)
                }
                LogStore.append(this, "serviço", "Iniciando Node.js: ${entry.absolutePath}")
                val code = bridgeLoaded.startNode(
                    arrayOf("node", entry.absolutePath), env, LogStore.file(this).absolutePath
                )
                LogStore.append(this, "serviço", "Node.js encerrou com código $code")
                Log.w(TAG, "Node.js encerrou com código $code")
            } catch (t: Throwable) {
                LogStore.error(this, "serviço", "Falha ao iniciar o Node.js", t)
                Log.e(TAG, "Falha ao iniciar o Node.js", t)
            }
            stopSelf()
        }, "nodejs", 8L * 1024 * 1024).start()
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { LogStore.append(this, "serviço", "Servidor desligado") }
        bridge?.stop()
        wakeLock?.release()
        super.onDestroy()
        // Encerra o processo ":node" (e o Node junto)
        Process.killProcess(Process.myPid())
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        channel.description = getString(R.string.channel_description)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, NodeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    companion object {
        private const val TAG = "NodeService"
        private const val CHANNEL = "bot"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "br.figurinhacomaudio.admin.STOP"

        @Volatile
        private var started = false

        fun start(context: Context) {
            Prefs(context).serverEnabled = true
            ContextCompat.startForegroundService(context, Intent(context, NodeService::class.java))
        }

        fun stop(context: Context) {
            Prefs(context).serverEnabled = false
            context.stopService(Intent(context, NodeService::class.java))
        }
    }
}
