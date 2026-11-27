package br.figurinhacomaudio.admin.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner as LifecycleOwnerLocal
import androidx.lifecycle.repeatOnLifecycle
import br.figurinhacomaudio.admin.data.BotStatus
import br.figurinhacomaudio.admin.ui.MainViewModel
import br.figurinhacomaudio.admin.ui.ServerState
import br.figurinhacomaudio.admin.ui.UiState
import br.figurinhacomaudio.admin.ui.components.QrCode

@Composable
fun DashboardScreen(state: UiState, vm: MainViewModel, onOpenLogs: () -> Unit) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ServerCard(state, vm)
        state.failure?.let { FailureCard(it, onOpenLogs) }
        BatteryCard()
        if (state.server == ServerState.RUNNING) {
            val status = state.status
            if (status != null) {
                ConnectionCard(status, state, vm)
                StatsCard(status)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ------------------------------------------------------------------ servidor

@Composable
private fun ServerCard(state: UiState, vm: MainViewModel) {
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.startServer()
    }
    val running = state.server != ServerState.STOPPED
    val container by animateColorAsState(
        if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "server"
    )
    val content = if (running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface

    Card(
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .background(content.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when (state.server) {
                            ServerState.RUNNING -> "Servidor ligado"
                            ServerState.STARTING -> "Iniciando…"
                            ServerState.STOPPED -> "Servidor desligado"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        when (state.server) {
                            ServerState.RUNNING -> "O bot está rodando neste celular" +
                                (state.status?.let { " · ${uptime(it.uptimeSeconds)}" } ?: "")
                            ServerState.STARTING -> "Preparando o Node.js (a primeira vez demora um pouco)"
                            ServerState.STOPPED -> "Ligue para o bot começar a responder"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            AnimatedVisibility(state.server == ServerState.STARTING) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (running) {
                FilledTonalButton(onClick = vm::stopServer, modifier = Modifier.fillMaxWidth()) {
                    Text("Desligar servidor")
                }
            } else {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else vm.startServer()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Ligar servidor") }
            }
        }
    }
}

@Composable
private fun FailureCard(message: String, onOpenLogs: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            leadingContent = { Icon(Icons.Outlined.Error, null) },
            headlineContent = { Text(message) },
            supportingContent = { Text("Abra os logs para ver o motivo. Dá para compartilhar o texto de lá.") }
        )
        TextButton(
            onClick = onOpenLogs,
            modifier = Modifier
                .align(Alignment.End)
                .padding(end = 8.dp, bottom = 8.dp)
        ) { Text("Ver logs") }
    }
}

/** Sem isenção de otimização de bateria o Android pode matar o bot com a tela desligada. */
@SuppressLint("BatteryLife")
@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    val power = context.getSystemService(PowerManager::class.java)
    var ignoring by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    val lifecycle = LifecycleOwnerLocal.current
    androidx.compose.runtime.LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            ignoring = power.isIgnoringBatteryOptimizations(context.packageName)
        }
    }
    if (ignoring) return
    OutlinedCard(shape = MaterialTheme.shapes.extraLarge) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            leadingContent = { Icon(Icons.Outlined.BatteryAlert, null, tint = MaterialTheme.colorScheme.tertiary) },
            headlineContent = { Text("Manter o bot ativo") },
            supportingContent = { Text("Permita rodar em segundo plano sem restrição de bateria para o bot não parar com a tela desligada.") }
        )
        TextButton(
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                )
            },
            modifier = Modifier
                .align(Alignment.End)
                .padding(end = 8.dp, bottom = 8.dp)
        ) { Text("Permitir") }
    }
}

// ------------------------------------------------------------------ WhatsApp

@Composable
private fun ConnectionCard(status: BotStatus, state: UiState, vm: MainViewModel) {
    ElevatedCard(shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (status.connection) {
                "open" -> Connected(status, state, vm)
                "qr" -> Pairing(status, state, vm)
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(16.dp))
                    Text("Conectando ao WhatsApp…", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun Connected(status: BotStatus, state: UiState, vm: MainViewModel) {
    var confirmLogout by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("WhatsApp conectado", style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(status.name, status.phone?.let { "+$it" }).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        headlineContent = { Text("Responder mensagens") },
        supportingContent = { Text(if (status.paused) "Pausado: o bot ignora o que chegar" else "O bot está atendendo") },
        trailingContent = {
            Switch(checked = !status.paused, enabled = !state.busy, onCheckedChange = { vm.setPaused(!it) })
        }
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = vm::restart, enabled = !state.busy, modifier = Modifier.weight(1f)) {
            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Reconectar")
        }
        OutlinedButton(onClick = { confirmLogout = true }, enabled = !state.busy, modifier = Modifier.weight(1f)) {
            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Desconectar")
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            icon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
            title = { Text("Desconectar o WhatsApp?") },
            text = { Text("O bot sai da conta. Para voltar, será preciso conectar de novo com QR code ou código.") },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; vm.logout() }) { Text("Desconectar") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun ColumnScope.Pairing(status: BotStatus, state: UiState, vm: MainViewModel) {
    // 0 = código pelo número (funciona no mesmo celular), 1 = QR code (outro aparelho escaneia)
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var number by rememberSaveable { mutableStateOf("55") }

    Text("Conectar o WhatsApp do bot", style = MaterialTheme.typography.titleMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = mode == 0, onClick = { mode = 0 },
            shape = SegmentedButtonDefaults.itemShape(0, 2),
            icon = { SegmentedButtonDefaults.Icon(mode == 0) { Icon(Icons.Outlined.Dialpad, null, Modifier.size(18.dp)) } }
        ) { Text("Código") }
        SegmentedButton(
            selected = mode == 1, onClick = { mode = 1 },
            shape = SegmentedButtonDefaults.itemShape(1, 2),
            icon = { SegmentedButtonDefaults.Icon(mode == 1) { Icon(Icons.Outlined.QrCode2, null, Modifier.size(18.dp)) } }
        ) { Text("QR code") }
    }

    if (mode == 0) {
        val code = state.pairingCode ?: status.pairingCode
        if (code == null) {
            Text(
                "Digite o número do WhatsApp que vai virar o bot (com DDI e DDD).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = number,
                onValueChange = { v -> number = v.filter { it.isDigit() }.take(15) },
                label = { Text("Número") },
                prefix = { Text("+") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { vm.requestPairing(number) },
                enabled = number.length >= 12 && !state.busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Gerar código") }
        } else {
            Text(
                code.chunked(4).joinToString("-"),
                style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 4.sp),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Steps(
                "Abra o WhatsApp do número do bot",
                "Toque em ⋮ › Aparelhos conectados › Conectar aparelho",
                "Escolha \"Conectar com número de telefone\" e digite o código"
            )
        }
    } else {
        val qr = status.qr
        if (qr != null) {
            QrCode(qr, Modifier
                .widthIn(max = 280.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally))
            Steps(
                "Abra o WhatsApp do número do bot em outro aparelho",
                "Toque em ⋮ › Aparelhos conectados › Conectar aparelho",
                "Aponte a câmera para o QR code (ele muda a cada ~20 s)"
            )
        } else {
            Text("Aguardando QR code…")
        }
    }
}

@Composable
private fun Steps(vararg steps: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, s ->
            Row {
                Text(
                    "${i + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                        .padding(top = 2.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(s, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// ------------------------------------------------------------------ estatísticas

@Composable
private fun StatsCard(status: BotStatus) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Estatísticas", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Figurinhas", status.stats.total, Icons.Outlined.StickyNote2, Modifier.weight(1f))
            Stat("Com áudio", status.stats.withAudio, Icons.Outlined.VolumeUp, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Animadas", status.stats.animated, Icons.Outlined.Movie, Modifier.weight(1f))
            Stat("Erros", status.stats.errors, Icons.Outlined.Error, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, icon: ImageVector, modifier: Modifier) {
    Card(
        modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(16.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.height(12.dp))
            Text("$value", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

private fun uptime(seconds: Long): String = when {
    seconds < 60 -> "agora"
    seconds < 3600 -> "há ${seconds / 60} min"
    seconds < 86400 -> "há ${seconds / 3600} h ${(seconds % 3600) / 60} min"
    else -> "há ${seconds / 86400} d ${(seconds % 86400) / 3600} h"
}
