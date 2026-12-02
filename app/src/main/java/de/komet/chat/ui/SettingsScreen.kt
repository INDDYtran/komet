package de.komet.chat.ui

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.komet.chat.llm.LocalModel

@Composable
fun SettingsScreen(state: UiState, vm: ChatViewModel, onBack: () -> Unit) {
    val settings = state.settings
    var prompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }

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
                LocalModel.entries.forEach { model ->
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
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("GPU nutzen", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Ohne GPU läuft alles auf der CPU – deutlich langsamer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Komet.Muted,
                    )
                }
                Switch(checked = settings.useGpu, onCheckedChange = { vm.setUseGpu(it) })
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Gedanken anzeigen", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Modell darf intern nachdenken (Budget 512 Tokens).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Komet.Muted,
                    )
                }
                Switch(checked = settings.thinking, onCheckedChange = { vm.setThinking(it) })
            }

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
                "Komet 0.1 · LiteRT-LM 0.20 · Gemma 4 (Apache 2.0). " +
                    "Modelle liegen unter /data/data/de.komet.chat/files/models.",
                style = MaterialTheme.typography.labelSmall,
                color = Komet.Muted,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }
}
