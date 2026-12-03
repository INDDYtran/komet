package de.komet.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.komet.chat.llm.DownloadState
import de.komet.chat.llm.LocalModel
import de.komet.chat.llm.ModelTier
import de.komet.chat.llm.gatedModels
import de.komet.chat.llm.humanBytes

private data class Preset(val label: String, val baseUrl: String, val model: String, val needsKey: Boolean)

private val presets = listOf(
    Preset("xAI", "https://api.x.ai/v1", "grok-4", true),
    Preset("OpenRouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct", true),
    Preset("Ollama (LAN)", "http://192.168.1.10:11434/v1", "llama3.2", false),
    Preset("LM Studio", "http://192.168.1.10:1234/v1", "local-model", false),
)

@Composable
fun MarketScreen(state: UiState, vm: ChatViewModel, onBack: () -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var prefill by remember { mutableStateOf<Preset?>(null) }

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
            Text("Connection-Markt", style = MaterialTheme.typography.titleMedium)
        }

        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            item { SectionLabel("Fürs S24 gedacht") }
            item {
                Text(
                    "Frei: ${humanBytes(state.freeBytes)} · Modelle brauchen ${humanBytes(
                        LocalModel.entries.minOf { it.approxBytes }
                    )} bis ${humanBytes(LocalModel.entries.maxOf { it.approxBytes })}. " +
                        "Am besten über WLAN laden. Platz zurückholen: bei der Karte auf Löschen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            items(LocalModel.core, key = { it.id }) { model ->
                LocalModelCard(model = model, state = state, vm = vm)
            }

            item { SectionLabel("Läuft auch") }
            item {
                Text(
                    "Gleiches Format, gleiche Runtime – nur anders abgestimmt. Nach dem Laden " +
                        "steht jedes dieser Modelle im Modus-Chip. Faustregel für 8 GB RAM: unter " +
                        "2 GB bleibt flüssig, darüber wird es zäh, über 3 GB ungemütlich.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            items(LocalModel.extras, key = { it.id }) { model ->
                LocalModelCard(model = model, state = state, vm = vm)
            }

            item {
                Text(
                    "Nicht im Katalog: ${gatedModels.joinToString(", ")}. Die Repos sind auf " +
                        "Hugging Face gesperrt (HTTP 401), ein Download ohne Konto scheitert – " +
                        "deshalb bietet die App sie gar nicht erst an.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                )
            }

            item { SectionLabel("API-Verbindungen") }
            if (state.connections.isEmpty()) {
                item {
                    Text(
                        "Noch keine Verbindung. Eigene Endpoints ergänzen den lokalen Modus, " +
                            "wenn du unterwegs mehr Leistung brauchst.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Komet.Muted,
                    )
                }
            }
            items(state.connections, key = { it.id }) { connection ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Komet.Surface)
                        .border(1.dp, Komet.Line, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(connection.label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                connection.modelId,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Komet.Muted,
                            )
                            Text(
                                connection.baseUrl,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Komet.Muted,
                            )
                        }
                        StatusDot(active = state.probe[connection.id]?.contains("erreichbar") == true)
                    }
                    state.probe[connection.id]?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (it.contains("erreichbar")) Komet.Accent else Komet.Danger,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Row(Modifier.padding(top = 8.dp)) {
                        TextButton(onClick = { vm.testConnection(connection.id) }) { Text("Testen") }
                        TextButton(onClick = { vm.deleteConnection(connection.id) }) {
                            Text("Löschen", color = Komet.Danger)
                        }
                    }
                }
            }

            item {
                Text(
                    "＋ Verbindung hinzufügen",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = Komet.Accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            prefill = null
                            showAdd = true
                        }
                        .padding(vertical = 14.dp),
                )
            }

            item { SectionLabel("Vorlagen") }
            items(presets, key = { it.label }) { preset ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Komet.Line, RoundedCornerShape(12.dp))
                        .clickable {
                            prefill = preset
                            showAdd = true
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(preset.label, style = MaterialTheme.typography.titleMedium)
                        Text(
                            preset.baseUrl,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Komet.Muted,
                        )
                    }
                    Text(
                        if (preset.needsKey) "Key nötig" else "ohne Key",
                        style = MaterialTheme.typography.labelSmall,
                        color = Komet.Muted,
                    )
                }
            }

            item {
                Text(
                    "API-Verbindungen senden deine Eingaben an den Anbieter. Lokale Modelle " +
                        "bleiben auf dem Gerät. Schlüssel liegen ausschließlich im Android-Keystore. " +
                        "http:// nur für Geräte in deinem eigenen Netz verwenden.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            }
        }
    }

    if (showAdd) {
        AddConnectionDialog(
            preset = prefill,
            onDismiss = { showAdd = false },
            onSave = { label, url, model, key ->
                vm.addConnection(label, url, model, key)
                showAdd = false
            },
        )
    }
}

@Composable
private fun LocalModelCard(model: LocalModel, state: UiState, vm: ChatViewModel) {
    val installed = state.installed[model.id] == true
    val download = state.downloads[model.id]
    val running = download is DownloadState.Progress || download is DownloadState.Verifying

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Komet.Surface)
            .border(1.dp, Komet.Line, RoundedCornerShape(14.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(model.label, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(8.dp))
                    StatusDot(active = installed)
                }
                Text(model.blurb, style = MaterialTheme.typography.bodyMedium, color = Komet.Muted)
                Text(
                    if (installed) "installiert · ${humanBytes(model.approxBytes)}"
                    else humanBytes(model.approxBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = Komet.Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            when {
                running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.width(18.dp),
                        strokeWidth = 2.dp,
                        color = Komet.Accent,
                    )
                    TextButton(onClick = { vm.cancelDownload() }) {
                        Text("Stopp", color = Komet.Muted)
                    }
                }
                installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.verifyModel(model) }) {
                        Text("Prüfen", color = Komet.Accent)
                    }
                    TextButton(onClick = { vm.deleteModel(model) }) {
                        Text("Löschen", color = Komet.Muted)
                    }
                }
                else -> TextButton(onClick = { vm.download(model) }) {
                    Text("Laden", color = Komet.Accent)
                }
            }
        }

        if (download is DownloadState.Progress) {
            val fraction = if (download.total > 0) {
                (download.bytes.toFloat() / download.total.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { fraction },
                color = Komet.Accent,
                trackColor = Komet.Raised,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .height(3.dp),
            )
            Text(
                "${humanBytes(download.bytes)} von ${humanBytes(download.total)} · läuft im Hintergrund weiter",
                style = MaterialTheme.typography.labelSmall,
                color = Komet.Muted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (download is DownloadState.Verifying) {
            Text(
                "Prüfsumme wird geprüft …",
                style = MaterialTheme.typography.labelSmall,
                color = Komet.Muted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        state.integrity[model.id]?.let { status ->
            Text(
                if (status == "geprüft") "Prüfsumme stimmt" else "Prüfsumme: $status",
                style = MaterialTheme.typography.labelSmall,
                color = if (status == "geprüft") Komet.Accent else Komet.Muted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun AddConnectionDialog(
    preset: Preset?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
) {
    var label by remember { mutableStateOf(preset?.label ?: "") }
    var url by remember { mutableStateOf(preset?.baseUrl ?: "") }
    var model by remember { mutableStateOf(preset?.model ?: "") }
    var key by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verbindung") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Base-URL") },
                    placeholder = { Text("https://api.x.ai/v1") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Modell-ID") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API-Key (optional)") },
                    singleLine = true,
                )
                if (url.trim().startsWith("http://")) {
                    Text(
                        "Unverschlüsselt. Nur für Endpoints in deinem eigenen Netz.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Komet.Danger,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank() && model.isNotBlank(),
                onClick = { onSave(label, url, model, key) },
            ) { Text("Hinzufügen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
