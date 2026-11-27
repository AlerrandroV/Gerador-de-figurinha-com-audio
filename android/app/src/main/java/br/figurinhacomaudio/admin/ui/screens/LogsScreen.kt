package br.figurinhacomaudio.admin.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import br.figurinhacomaudio.admin.data.LogEntry
import br.figurinhacomaudio.admin.ui.MainViewModel
import br.figurinhacomaudio.admin.ui.UiState
import kotlinx.coroutines.launch

/**
 * Logs do servidor gravados em arquivo pelo app e pelo Node.js.
 * Funciona mesmo com o servidor desligado ou quebrado.
 */
@Composable
fun LogsScreen(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by rememberSaveable { mutableIntStateOf(0) } // 0 = servidor, 1 = logcat
    var onlyProblems by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(source) { if (source == 1) vm.loadLogcat() }

    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SegmentedButton(selected = source == 0, onClick = { source = 0 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                Text("Servidor")
            }
            SegmentedButton(selected = source == 1, onClick = { source = 1 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                Text("Logcat")
            }
        }
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (source == 0) {
                FilterChip(selected = onlyProblems, onClick = { onlyProblems = !onlyProblems }, label = { Text("Só avisos e erros") })
            } else {
                AssistChip(onClick = vm::loadLogcat, label = { Text("Atualizar") }, leadingIcon = { Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp)) })
            }
            AssistChip(
                onClick = {
                    scope.launch {
                        val text = vm.logsForSharing(includeLogcat = source == 1)
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "Logs - Figurinhas com Áudio")
                            .putExtra(Intent.EXTRA_TEXT, text)
                        context.startActivity(Intent.createChooser(send, "Compartilhar logs"))
                    }
                },
                label = { Text("Compartilhar") },
                leadingIcon = { Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)) }
            )
            AssistChip(
                onClick = {
                    scope.launch {
                        val text = vm.logsForSharing(includeLogcat = source == 1)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("logs", text))
                    }
                },
                label = { Text("Copiar") },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)) }
            )
            AssistChip(
                onClick = { confirmClear = true },
                label = { Text("Limpar") },
                leadingIcon = { Icon(Icons.Outlined.DeleteSweep, null, Modifier.size(18.dp)) }
            )
        }

        if (source == 0) {
            val entries = if (onlyProblems) state.logs.filter { it.level in PROBLEM_LEVELS } else state.logs
            if (entries.isEmpty()) Empty("Sem logs ainda. Ligue o servidor para começar.")
            else LogList(entries.size) { i -> ServerLine(entries[i]) }
        } else {
            val lines = state.logcat
            if (lines == null) Empty("Carregando logcat…")
            else LogList(lines.size) { i -> LogcatLine(lines[i]) }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Limpar os logs?") },
            text = { Text("Apaga o arquivo de log do servidor. O logcat do sistema não é apagado.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearLogs() }) { Text("Limpar") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
        )
    }
}

private val PROBLEM_LEVELS = setOf("warn", "error", "fatal")

/** Lista com rolagem automática para o fim enquanto o usuário estiver no fim. */
@Composable
private fun LogList(count: Int, line: @Composable (Int) -> Unit) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    val atEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 2
        }
    }
    LaunchedEffect(atEnd, listState.isScrollInProgress) {
        if (listState.isScrollInProgress) follow = atEnd
    }
    LaunchedEffect(count) { if (follow && count > 0) listState.scrollToItem(count - 1) }

    Box(Modifier.fillMaxSize()) {
        SelectionContainer {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(List(count) { it }) { i, _ -> line(i) }
            }
        }
        if (!atEnd && count > 0) {
            SmallFloatingActionButton(
                onClick = { follow = true; scope.launch { listState.animateScrollToItem(count - 1) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) { Icon(Icons.Outlined.VerticalAlignBottom, "Ir para o fim") }
        }
    }
}

@Composable
private fun ServerLine(e: LogEntry) {
    val colors = MaterialTheme.colorScheme
    val color = when (e.level) {
        "error", "fatal" -> colors.error
        "warn" -> colors.tertiary
        "debug", "trace" -> colors.outline
        else -> colors.onSurface
    }
    val sourceColor = when {
        e.source.startsWith("node") -> colors.primary
        e.source.startsWith("ffmpeg") -> colors.secondary
        else -> colors.tertiary
    }
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = colors.outline)) { append(e.time.substringAfter(' ')) }
            append(" ")
            withStyle(SpanStyle(color = sourceColor)) { append(e.source.substringBefore(':')) }
            append(" ")
            withStyle(SpanStyle(color = color)) { append(e.message) }
        },
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    )
}

@Composable
private fun LogcatLine(line: String) {
    // formato "-v time": "11-26 20:39:45.258 E/Tag( pid): mensagem"
    val level = Regex("""^\S+ \S+ ([VDIWEF])/""").find(line)?.groupValues?.get(1)
    val color = when (level) {
        "E", "F" -> MaterialTheme.colorScheme.error
        "W" -> MaterialTheme.colorScheme.tertiary
        "V", "D" -> MaterialTheme.colorScheme.outline
        else -> Color.Unspecified
    }
    Text(line, color = color, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
}
