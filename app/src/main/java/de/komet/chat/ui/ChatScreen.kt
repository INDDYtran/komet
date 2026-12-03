package de.komet.chat.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import de.komet.chat.llm.ImagePreprocessor
import de.komet.chat.llm.LocalEngine
import de.komet.chat.llm.LocalModel
import de.komet.chat.llm.ModeRef
import de.komet.chat.util.Speaker
import java.io.File

@Composable
fun ChatScreen(
    state: UiState,
    vm: ChatViewModel,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    var showModes by remember { mutableStateOf(false) }
    var showAttach by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    var listening by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val voice = remember {
        VoiceInput(
            context = context,
            onResult = { text ->
                listening = false
                vm.updateInput(if (state.input.isBlank()) text else "${state.input} $text")
            },
            onError = { message ->
                listening = false
                vm.showNotice(message)
            },
        )
    }
    DisposableEffect(Unit) { onDispose { voice.destroy() } }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) voice.start() else vm.showNotice("Ohne Mikrofon-Zugriff gibt es keine Spracheingabe.")
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let(vm::attach)
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(LocalEngine.MAX_IMAGES),
    ) { uris -> if (uris.isNotEmpty()) vm.attachAll(uris) }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::attachPdf)
    }

    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text?.length) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Komet.Ink)
            .imePadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onMenu) {
                Icon(Icons.Default.Menu, contentDescription = "Chats", tint = Komet.Text)
            }
            Text("Komet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            ModeChip(state = state, onClick = { showModes = true })
        }

        if (state.status != null || state.liveTps != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.5.dp,
                    color = Komet.Accent,
                )
                Text(
                    buildString {
                        append(state.status ?: "Antwort entsteht …")
                        state.liveTps?.let { append(" · ${"%.1f".format(it)} tok/s") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Komet.Muted,
                )
            }
        }

        Box(Modifier.weight(1f)) {
            if (state.messages.isEmpty()) {
                EmptyState(onPick = { vm.updateInput(it) })
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageRow(
                            message = message,
                            isLast = message.id == state.messages.lastOrNull()?.id,
                            busy = state.busy,
                            onRegenerate = vm::regenerate,
                            onContinue = vm::continueAnswer,
                        )
                    }
                }
            }
        }

        ContextBanner(state = state, onReset = vm::resetContext)

        Composer(
            state = state,
            listening = listening,
            onInput = vm::updateInput,
            onSend = vm::send,
            onStop = vm::stop,
            onAttachClick = { showAttach = true },
            onRemoveAttachment = vm::removeAttachment,
            onMic = {
                if (listening) {
                    voice.stop()
                    listening = false
                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    voice.start()
                } else {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
        )
    }

    if (showModes) {
        ModeDialog(state = state, onDismiss = { showModes = false }, onSelect = {
            vm.setMode(it)
            showModes = false
        })
    }

    if (showAttach) {
        AlertDialog(
            onDismissRequest = { showAttach = false },
            title = { Text("Anhängen") },
            text = {
                Column {
                    SheetRow("Kamera") {
                        showAttach = false
                        val (_, uri) = ImagePreprocessor.cameraTarget(context)
                        cameraUri = uri
                        cameraLauncher.launch(uri)
                    }
                    SheetRow("Galerie (bis zu ${LocalEngine.MAX_IMAGES})") {
                        showAttach = false
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    }
                    SheetRow("PDF (erste ${LocalEngine.MAX_IMAGES} Seiten)") {
                        showAttach = false
                        pdfLauncher.launch(arrayOf("application/pdf"))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAttach = false }) { Text("Abbrechen") }
            },
        )
    }
}

@Composable
private fun SheetRow(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 4.dp),
    )
}

@Composable
private fun ModeChip(state: UiState, onClick: () -> Unit) {
    val mode = ModeRef.parse(state.chat?.mode ?: state.settings.defaultMode)
    val label = when (mode) {
        is ModeRef.Local -> mode.model.label
        is ModeRef.Remote -> state.connections.firstOrNull { it.id == mode.connectionId }?.label ?: "API"
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, Komet.Line, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(Komet.Accent),
        )
        Spacer(Modifier.width(7.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Icon(
            Icons.Default.ArrowDropDown,
            contentDescription = "Modus",
            tint = Komet.Muted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ModeDialog(state: UiState, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    val current = state.chat?.mode ?: state.settings.defaultMode
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modus") },
        text = {
            Column {
                LocalModel.selectable { state.installed[it.id] == true }.forEach { model ->
                    val installed = state.installed[model.id] == true
                    ModeRow(
                        title = model.label,
                        subtitle = if (installed) model.blurb else "${model.blurb} · noch nicht geladen",
                        selected = current == "local:${model.id}",
                        enabled = installed,
                        onClick = { onSelect("local:${model.id}") },
                    )
                }
                state.connections.forEach { connection ->
                    ModeRow(
                        title = connection.label,
                        subtitle = "${connection.modelId} · API",
                        selected = current == "remote:${connection.id}",
                        enabled = true,
                        onClick = { onSelect("remote:${connection.id}") },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
    )
}

@Composable
private fun ModeRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Text(
            text = title + if (selected) "  ✓" else "",
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) Komet.Text else Komet.Muted,
        )
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Komet.Muted)
    }
}

@Composable
private fun EmptyState(onPick: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text("Komet", style = MaterialTheme.typography.headlineSmall, fontSize = 34.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Läuft komplett auf deinem S24. Kein Netz, kein Konto.",
            style = MaterialTheme.typography.bodyMedium,
            color = Komet.Muted,
        )
        Spacer(Modifier.height(26.dp))
        listOf(
            "Erklär mir ein Foto von einem Gerät",
            "Fasse diesen Text in drei Sätzen zusammen",
            "Schreib mir ein Kotlin-Snippet für einen Timer",
        ).forEach { suggestion ->
            Text(
                text = suggestion,
                style = MaterialTheme.typography.bodyMedium,
                color = Komet.Text,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, Komet.Line, RoundedCornerShape(10.dp))
                    .clickable { onPick(suggestion) }
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: UiMessage,
    isLast: Boolean,
    busy: Boolean,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
) {
    val isUser = message.role == "user"
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var menu by remember(message.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            Modifier.fillMaxWidth(if (isUser) 0.86f else 1f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        ) {
            if (message.imagePaths.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.imagePaths.forEach { path ->
                        AsyncImage(
                            model = File(path),
                            contentDescription = "Anhang",
                            modifier = Modifier
                                .heightIn(max = 200.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .padding(bottom = 8.dp),
                        )
                    }
                }
            }
            if (isUser) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Komet.Raised)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(message.text, style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                Column(Modifier.combinedClickable(onClick = {}, onLongClick = { menu = true })) {
                    message.thinking?.let { thinking ->
                        var open by remember(message.id) { mutableStateOf(false) }
                        Text(
                            text = if (open) "Gedanken ausblenden" else "Gedanken",
                            style = MaterialTheme.typography.labelSmall,
                            color = Komet.Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { open = !open }
                                .padding(vertical = 4.dp, horizontal = 6.dp),
                        )
                        if (open) {
                            Text(
                                thinking,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Komet.Muted,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                    }
                    SelectionContainer {
                        Markdown(message.text, streaming = message.streaming)
                    }
                    if (message.error) {
                        Text(
                            "Fehler",
                            style = MaterialTheme.typography.labelSmall,
                            color = Komet.Danger,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (message.incomplete) {
                        Text(
                            "abgebrochen – »Weiter« setzt an dieser Stelle fort",
                            style = MaterialTheme.typography.labelSmall,
                            color = Komet.Muted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (isLast && !busy && !message.streaming) {
                        Row(Modifier.padding(top = 2.dp)) {
                            Text(
                                "Weiter",
                                style = MaterialTheme.typography.labelSmall,
                                color = Komet.Muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onContinue)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Kopieren") },
                        onClick = {
                            menu = false
                            clipboard.setText(AnnotatedString(message.text))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Vorlesen") },
                        onClick = {
                            menu = false
                            Speaker.speak(context, message.text)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Teilen") },
                        onClick = {
                            menu = false
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, message.text)
                            }
                            context.startActivity(Intent.createChooser(send, "Antwort teilen"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Weiter schreiben") },
                        onClick = {
                            menu = false
                            onContinue()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Neu generieren") },
                        onClick = {
                            menu = false
                            onRegenerate()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ContextBanner(state: UiState, onReset: () -> Unit) {
    val tokens = state.contextTokens
    val nearlyFull = tokens != null && tokens > state.contextLimit * 3 / 4
    if (!nearlyFull && state.droppedTurns == 0) return
    val detail = when {
        state.droppedTurns > 0 && tokens != null ->
            "${state.droppedTurns} ältere Nachrichten bleiben außen vor · $tokens / ${state.contextLimit} Tokens"
        state.droppedTurns > 0 -> "${state.droppedTurns} ältere Nachrichten bleiben außen vor"
        tokens != null -> "Kontext zu ${tokens * 100 / state.contextLimit} % voll"
        else -> "Kontext fast voll"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Komet.Raised)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            detail,
            style = MaterialTheme.typography.labelSmall,
            color = Komet.Muted,
            modifier = Modifier.weight(1f),
        )
        Text(
            "Leeren",
            style = MaterialTheme.typography.labelSmall,
            color = Komet.Accent,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onReset)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun Composer(
    state: UiState,
    listening: Boolean,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttachClick: () -> Unit,
    onRemoveAttachment: (Int) -> Unit,
    onMic: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Komet.Ink)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (state.attachments.isNotEmpty()) {
            Row(
                Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.attachments.forEachIndexed { index, attachment ->
                    Box {
                        AsyncImage(
                            model = attachment.file,
                            contentDescription = "Vorschau",
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Komet.Ink)
                                .clickable { onRemoveAttachment(index) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Entfernen",
                                tint = Komet.Text,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Komet.Surface)
                .border(1.dp, Komet.Line, RoundedCornerShape(24.dp))
                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(onClick = onAttachClick) {
                Icon(Icons.Default.Add, contentDescription = "Anhängen", tint = Komet.Muted)
            }
            Box(
                Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp),
            ) {
                if (state.input.isEmpty()) {
                    Text(
                        if (listening) "Ich höre zu …" else "Frag Komet …",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Komet.Muted,
                    )
                }
                BasicTextField(
                    value = state.input,
                    onValueChange = onInput,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Komet.Text),
                    cursorBrush = SolidColor(Komet.Accent),
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            IconButton(onClick = onMic) {
                Text(
                    "🎙",
                    fontSize = 17.sp,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Box(
                Modifier
                    .padding(2.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (state.busy) Komet.Raised else Komet.Accent)
                    .clickable { if (state.busy) onStop() else onSend() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (state.busy) Icons.Default.Close else Icons.Default.Send,
                    contentDescription = if (state.busy) "Stop" else "Senden",
                    tint = if (state.busy) Komet.Text else Color.Black,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Text(
            "Lokal auf dem Gerät · Gemma & Qwen · keine Cloud",
            style = MaterialTheme.typography.labelSmall,
            color = Komet.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
    }
}
