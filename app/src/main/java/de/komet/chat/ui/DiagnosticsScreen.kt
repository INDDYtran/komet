package de.komet.chat.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.komet.chat.llm.LocalModel
import de.komet.chat.util.Diag
import de.komet.chat.util.ImageStore
import java.io.File

@Composable
fun DiagnosticsScreen(state: UiState, vm: ChatViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    // Live list: the StateFlow emits on every new line, no polling needed. Keys are the
    // monotonic sequence numbers, so identical messages cannot collide.
    val log by Diag.entries.collectAsStateWithLifecycle()
    val modelsDir = remember(state.installed) {
        File(context.filesDir, "models").listFiles()?.associateBy { it.name } ?: emptyMap()
    }
    val selfTest = state.selfTest

    Column(
        Modifier
            .fillMaxSize()
            .background(Komet.Ink),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Zurück", tint = Komet.Text)
            }
            Text("Diagnose", style = MaterialTheme.typography.titleMedium)
        }

        LazyColumn(
            Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
        ) {
            item {
                SectionLabel("Gerät")
                Text(
                    Diag.deviceReport(context),
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Komet.Muted,
                )
                Text(
                    "Anhänge: ${ImageStore.totalBytes(context) / (1024 * 1024)} MB · " +
                        "Modelle frei: ${state.freeBytes / (1024 * 1024)} MB",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Komet.Muted,
                )
            }

            item {
                SectionLabel("Modelle auf dem Gerät")
                LocalModel.entries.forEach { model ->
                    val file = modelsDir[model.fileName]
                    val size = if (file != null) "${file.length() / (1024 * 1024)} MB" else "nicht vorhanden"
                    val status = state.integrity[model.id]
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(
                            "${model.label} · ${model.fileName} · $size",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (file != null) Komet.Text else Komet.Muted,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (file != null) {
                                TextButton(onClick = { vm.verifyModel(model) }) {
                                    Text("Prüfen", style = MaterialTheme.typography.labelSmall, color = Komet.Accent)
                                }
                            }
                            status?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (it == "geprüft") Komet.Accent else Komet.Muted,
                                )
                            }
                        }
                    }
                }
                if (state.contextTokens != null) {
                    Text(
                        "Kontext: ${state.contextTokens} / ${state.contextLimit} Tokens" +
                            if (state.droppedTurns > 0) " · ${state.droppedTurns} Nachrichten ausgelassen" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Komet.Muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    "Thermalstatus: ${state.thermal ?: Diag.thermalLabel(context)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            item {
                SectionLabel("Selbsttest")
                Text(
                    "Ein fester Prompt auf einem frischen Chat: Time-to-first-token und Decode-Tempo. " +
                        "Blockiert das Modell kurz, dein aktueller Chat bleibt unberührt.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                )
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !state.selfTestRunning,
                        onClick = { vm.runSelfTest() },
                    ) { Text("Selbsttest starten", color = Komet.Accent) }
                    if (state.selfTestRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(start = 8.dp),
                            color = Komet.Accent,
                            strokeWidth = 2.dp,
                        )
                    }
                }
                selfTest?.let { result ->
                    if (result.error != null) {
                        Text(
                            "${result.label}: Fehler – ${result.error}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Komet.Danger,
                        )
                    } else {
                        Text(
                            "${result.label}: TTFT ${result.ttftMs} ms · " +
                                "${String.format("%.1f", result.tokPerSec)} tok/s " +
                                "(${result.chunks} chunks in ${result.decodeMs} ms)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Komet.Text,
                        )
                        Text(
                            "tok/s ist über die Streaming-Chunks geschätzt, ein Chunk entspricht " +
                                "in der Regel einem Token.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Komet.Muted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            item {
                SectionLabel("Aktionen")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val file = Diag.export(context)
                        context.startActivity(
                            Intent.createChooser(Diag.shareIntent(context, file), "Komet-Log teilen"),
                        )
                    }) { Text("Log teilen", color = Komet.Accent) }

                    TextButton(onClick = { vm.resetContext() }) {
                        Text("Kontext leeren", color = Komet.Muted)
                    }
                }
            }

            item { SectionLabel("Log (${log.size} Zeilen)") }
            items(log.asReversed(), key = { it.seq }) { entry ->
                Text(
                    entry.text,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = if (entry.text.contains("!]")) Komet.Danger else Komet.Muted,
                    modifier = Modifier.padding(vertical = 1.dp),
                )
            }
        }
    }
}
