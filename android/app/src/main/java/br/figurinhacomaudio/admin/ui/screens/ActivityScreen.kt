package br.figurinhacomaudio.admin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import br.figurinhacomaudio.admin.data.LogLine
import br.figurinhacomaudio.admin.data.RecentSticker
import br.figurinhacomaudio.admin.ui.ServerState
import br.figurinhacomaudio.admin.ui.UiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActivityScreen(state: UiState) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SegmentedButton(selected = tab == 0, onClick = { tab = 0 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                Text("Figurinhas")
            }
            SegmentedButton(selected = tab == 1, onClick = { tab = 1 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                Text("Logs")
            }
        }
        when {
            state.server != ServerState.RUNNING -> Empty("Ligue o servidor para ver a atividade")
            tab == 0 -> Recent(state.recent)
            else -> Logs(state.logs)
        }
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Inbox, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(12.dp))
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val timeFormat = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())

@Composable
private fun Recent(items: List<RecentSticker>) {
    if (items.isEmpty()) return Empty("Nenhuma figurinha gerada ainda")
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        items(items, key = { "${it.ts}-${it.chat}" }) { item ->
            ListItem(
                leadingContent = {
                    Box(
                        Modifier
                            .size(40.dp)
                            .background(
                                if (item.ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            when {
                                !item.ok -> Icons.Outlined.ErrorOutline
                                item.kind == "video" -> Icons.Outlined.Movie
                                item.kind == "sticker" -> Icons.Outlined.StickyNote2
                                else -> Icons.Outlined.Image
                            },
                            null,
                            tint = if (item.ok) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                },
                headlineContent = {
                    Text(
                        if (!item.ok) "Falha ao gerar"
                        else if (item.animated) "Figurinha animada" else "Figurinha estática"
                    )
                },
                supportingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (item.group) Icons.Outlined.Group else Icons.Outlined.Person, null,
                            Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(4.dp))
                        Text("${item.chat} · ${timeFormat.format(Date(item.ts))}")
                    }
                },
                trailingContent = {
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                when (item.audio) {
                                    "own" -> "Áudio do vídeo"
                                    "custom" -> "Áudio próprio"
                                    else -> "Sem áudio"
                                }
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (item.audio == "none") MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.tertiaryContainer
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun Logs(lines: List<LogLine>) {
    if (lines.isEmpty()) return Empty("Sem logs por enquanto")
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { listState.animateScrollToItem(lines.lastIndex) }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items(lines, key = { it.seq }) { line ->
            val color = when (line.level) {
                "error", "fatal" -> MaterialTheme.colorScheme.error
                "warn" -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurface
            }
            Text(
                "${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(line.ts))}  ${line.msg}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = color
            )
        }
    }
}
