package de.komet.chat.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.komet.chat.BuildConfig
import de.komet.chat.llm.LocalModel
import de.komet.chat.llm.humanBytes
import de.komet.chat.util.ImageStore

@Composable
fun SettingsScreen(state: UiState, vm: ChatViewModel, onBack: () -> Unit) {
    val settings = state.settings
    val context = LocalContext.current
    var prompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    val imageBytes = remember(state.installed, state.messages.size) { ImageStore.totalBytes(context) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importJson)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Komet.Ink)
            .verticalScroll(rememberScrollState()),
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
            Text("Einstellungen", style = MaterialTheme.typography.titleMedium)
        }

        Column(Modifier.padding(horizontal = 16.dp)) {
            SectionLabel("Standard-Modus")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalModel.selectable { state.installed[it.id] == true }.forEach { model ->
                    Chip(
                        text = model.label,
                        selected = settings.defaultMode == "local:${model.id}",
                        onClick = { vm.setDefaultMode("local:${model.id}") },
                    )
                }
            }
            if (state.connections.isNotEmpty()) {
                Text(
                    "API-Verbindungen wählst du pro Chat über den Modus-Chip.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            SectionLabel("Temperatur · ${"%.2f".format(settings.temperature)}")
            Slider(
                value = settings.temperature,
                onValueChange = { vm.setTemperature(it) },
                valueRange = 0f..1.5f,
            )

            SectionLabel("Bild-Detail (visuelle Tokens)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(70, 140, 280, 560, 1120).forEach { budget ->
                    Chip(
                        text = budget.toString(),
                        selected = settings.imageDetail == budget,
                        onClick = { vm.setImageDetail(budget) },
                    )
                }
            }
            Text(
                "Höher = mehr Details (Kleingedrucktes, Dokumente), aber langsamer. " +
                    "280 ist ein guter Kompromiss auf dem S24.",
                style = MaterialTheme.typography.bodyMedium,
                color = Komet.Muted,
                modifier = Modifier.padding(top = 6.dp),
            )

            SectionLabel("Backend")
            SettingSwitch(
                title = "GPU nutzen",
                detail = "Ohne GPU läuft alles auf der CPU – deutlich langsamer.",
                checked = settings.useGpu,
                onChange = { vm.setUseGpu(it) },
            )
            SettingSwitch(
                title = "Gedanken anzeigen",
                detail = "Modell darf intern nachdenken (Budget 512 Tokens).",
                checked = settings.thinking,
                onChange = { vm.setThinking(it) },
            )

            SectionLabel("Sperre")
            SettingSwitch(
                title = "App-Sperre",
                detail = "Fingerabdruck oder Gerätesperre beim Start. Chats liegen unverschlüsselt " +
                    "im App-Speicher – das hier ist der Schutz davor, dass jemand mit deinem " +
                    "entsperrten Handy mitliest.",
                checked = settings.appLock,
                onChange = { vm.setAppLock(it) },
            )

            SectionLabel("Daten")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = vm::exportAll) { Text("Alle Chats exportieren", color = Komet.Accent) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) }) {
                    Text("Export importieren", color = Komet.Accent)
                }
            }
            Text(
                "Anhänge: ${humanBytes(imageBytes)} · frei: ${humanBytes(state.freeBytes)}. " +
                    "Der Export ist JSON bzw. Markdown, Bilder werden nicht mitgeschrieben.",
                style = MaterialTheme.typography.bodyMedium,
                color = Komet.Muted,
            )

            SectionLabel("System-Prompt")
            OutlinedTextField(
                value = prompt,
                onValueChange = {
                    prompt = it
                    vm.setSystemPrompt(it)
                },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                "Komet ${BuildConfig.VERSION_NAME} · LiteRT-LM 0.16.1 · Gemma 4 und Qwen3 lokal. " +
                    "Modelle liegen unter /data/data/de.komet.chat/files/models.",
                style = MaterialTheme.typography.labelSmall,
                color = Komet.Muted,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    detail: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = Komet.Muted)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
