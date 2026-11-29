package br.figurinhacomaudio.admin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import br.figurinhacomaudio.admin.data.BotConfig
import br.figurinhacomaudio.admin.ui.MainViewModel
import br.figurinhacomaudio.admin.ui.ServerState
import br.figurinhacomaudio.admin.ui.UiState
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(state: UiState, vm: MainViewModel) {
    val saved = state.config
    var draft by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { draft = saved }

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Section("Aplicativo") {
            SwitchRow(
                "Iniciar com o celular",
                "Liga o servidor automaticamente quando o celular reinicia",
                state.autoStart, vm::setAutoStart
            )
        }

        val cfg = draft
        if (state.server != ServerState.RUNNING || cfg == null) {
            Text(
                "Ligue o servidor para editar os ajustes do bot.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            return@Column
        }
        val update = { c: BotConfig -> draft = c }

        Section("Figurinha") {
            Field("Nome do pacote", cfg.packName) { update(cfg.copy(packName = it)) }
            Field("Autor", cfg.packAuthor) { update(cfg.copy(packAuthor = it)) }
            Choice(
                "Enquadramento",
                listOf("contain" to "Encaixar", "cover" to "Cortar"),
                cfg.fit
            ) { update(cfg.copy(fit = it)) }
            SliderRow("Duração máxima do vídeo", cfg.maxVideoSeconds, 1..30, "s") {
                update(cfg.copy(maxVideoSeconds = it))
            }
            SliderRow("Tamanho máximo do arquivo", cfg.maxWebpKb, 100..1000, " KB", step = 50) {
                update(cfg.copy(maxWebpKb = it))
            }
        }

        Section("Áudio") {
            SliderRow("Duração máxima do áudio", cfg.maxAudioSeconds, 1..60, "s") {
                update(cfg.copy(maxAudioSeconds = it))
            }
            Choice(
                "Qualidade",
                listOf("24k", "32k", "48k", "64k", "96k").map { it to it },
                cfg.audioBitrate
            ) { update(cfg.copy(audioBitrate = it)) }
            SwitchRow("Enviar como mensagem de voz", "Marca o áudio da figurinha como gravação (ptt)", cfg.audioPtt) {
                update(cfg.copy(audioPtt = it))
            }
        }

        Section("Bot") {
            Field("Prefixo dos comandos", cfg.prefix) { update(cfg.copy(prefix = it.take(3))) }
            SwitchRow(
                "Só eu",
                "Responde só ao dono do número: no chat consigo mesmo e aos comandos que você manda em qualquer conversa",
                cfg.onlyMe
            ) { update(cfg.copy(onlyMe = it)) }
            SwitchRow("Responder em grupos", "Só a comandos ou a quem já começou a conversa", cfg.allowGroups) {
                update(cfg.copy(allowGroups = it))
            }
            SliderRow("Tempo de espera pela próxima mídia", cfg.sessionMinutes, 1..60, " min") {
                update(cfg.copy(sessionMinutes = it))
            }
        }

        Section("Avançado") {
            Choice(
                "Formato da figurinha com som",
                listOf("wrapped" to "Padrão (134)", "flat" to "Alternativo"),
                cfg.soundStickerFormat
            ) { update(cfg.copy(soundStickerFormat = it)) }
            Text(
                "O formato das figurinhas com som não é oficial. Se o som parar de chegar após uma atualização do WhatsApp, teste o alternativo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { draft = saved }, enabled = draft != saved) { Text("Descartar") }
            Spacer(Modifier.padding(4.dp))
            Button(onClick = { vm.saveConfig(cfg) }, enabled = draft != saved && !state.busy) {
                Icon(Icons.Outlined.Save, null)
                Spacer(Modifier.padding(4.dp))
                Text("Salvar")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
        )
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(Modifier.padding(vertical = 8.dp), content = content)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) }
    )
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = value.isBlank(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    )
}

@Composable
private fun SliderRow(label: String, value: Int, range: IntRange, unit: String, step: Int = 1, onChange: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("$value$unit", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange((it / step).roundToInt() * step) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0).let { if (it > 60) 0 else it }
        )
    }
}

@Composable
private fun Choice(label: String, options: List<Pair<String, String>>, selected: String, onChange: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, text) ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    label = { Text(text, maxLines = 1) }
                )
            }
        }
    }
}
