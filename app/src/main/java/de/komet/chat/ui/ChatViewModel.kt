package de.komet.chat.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.komet.chat.KometApp
import de.komet.chat.data.AppSettings
import de.komet.chat.data.ConnectionEntity
import de.komet.chat.data.ConversationEntity
import de.komet.chat.data.MessageEntity
import de.komet.chat.data.MessageKind
import de.komet.chat.llm.BackendException
import de.komet.chat.llm.ChatBackend
import de.komet.chat.llm.Chunk
import de.komet.chat.llm.DownloadBus
import de.komet.chat.llm.DownloadState
import de.komet.chat.llm.GenerationService
import de.komet.chat.llm.HistoryBudget
import de.komet.chat.llm.ImagePreprocessor
import de.komet.chat.llm.LocalBackend
import de.komet.chat.llm.LocalEngine
import de.komet.chat.llm.LocalModel
import de.komet.chat.llm.ModeRef
import de.komet.chat.llm.ModelDownloadService
import de.komet.chat.llm.RemoteBackend
import de.komet.chat.llm.SelfTestResult
import de.komet.chat.llm.Turn
import de.komet.chat.util.Diag
import de.komet.chat.util.ImageStore
import de.komet.chat.util.Speaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class AppScreen { Chat, Market, Settings, Diagnostics }

data class UiMessage(
    val id: String,
    val role: String,
    val text: String,
    val imagePaths: List<String> = emptyList(),
    val thinking: String? = null,
    val streaming: Boolean = false,
    val error: Boolean = false,
    val incomplete: Boolean = false,
    val kind: String = MessageKind.NORMAL,
)

data class UiState(
    val screen: AppScreen = AppScreen.Chat,
    val settingsLoaded: Boolean = false,
    val chats: List<ConversationEntity> = emptyList(),
    val chat: ConversationEntity? = null,
    val messages: List<UiMessage> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val connections: List<ConnectionEntity> = emptyList(),
    val input: String = "",
    val attachments: List<ImagePreprocessor.Prepared> = emptyList(),
    val busy: Boolean = false,
    val status: String? = null,
    val notice: String? = null,
    val undoAvailable: Boolean = false,
    val installed: Map<String, Boolean> = emptyMap(),
    val downloads: Map<String, DownloadState> = emptyMap(),
    val integrity: Map<String, String> = emptyMap(),
    val freeBytes: Long = 0L,
    val probe: Map<String, String> = emptyMap(),
    val selfTest: SelfTestResult? = null,
    val selfTestRunning: Boolean = false,
    val contextTokens: Int? = null,
    val contextLimit: Int = LocalEngine.CONTEXT_TOKENS,
    val droppedTurns: Int = 0,
    val liveTps: Double? = null,
    val thermal: String? = null,
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as KometApp).graph
    private val convDao = graph.db.conversations()
    private val msgDao = graph.db.messages()
    private val connDao = graph.db.connections()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val stored = MutableStateFlow<List<MessageEntity>>(emptyList())
    private val live = MutableStateFlow<Live?>(null)
    private var messageJob: Job? = null
    private var generationJob: Job? = null
    private val backends = mutableMapOf<String, ChatBackend>()

    private var lastDeleted: Pair<ConversationEntity, List<MessageEntity>>? = null
    private var pendingShareText: String? = null
    private var pendingShareImage: Uri? = null

    internal data class Live(
        val id: String,
        val text: String,
        val thinking: String,
        val error: Boolean,
        val incomplete: Boolean = false,
    )

    init {
        viewModelScope.launch {
            graph.settings.flow.collect { settings ->
                _state.update { it.copy(settings = settings, settingsLoaded = true) }
            }
        }
        viewModelScope.launch {
            convDao.observeAll().collect { chats ->
                _state.update { current ->
                    current.copy(
                        chats = chats,
                        chat = current.chat?.let { active -> chats.firstOrNull { it.id == active.id } ?: active },
                    )
                }
            }
        }
        viewModelScope.launch {
            connDao.observeAll().collect { conns -> _state.update { it.copy(connections = conns) } }
        }
        viewModelScope.launch {
            DownloadBus.state.collect { active ->
                _state.update { it.copy(downloads = active) }
                active.forEach { (id, download) ->
                    when (download) {
                        is DownloadState.Done -> {
                            refreshInstalled()
                            _state.update {
                                it.copy(notice = "${LocalModel.fromId(id)?.label ?: id} ist bereit.")
                            }
                            DownloadBus.clear(id)
                        }
                        is DownloadState.Failed -> {
                            _state.update { it.copy(notice = download.message) }
                            DownloadBus.clear(id)
                        }
                        else -> Unit
                    }
                }
            }
        }
        viewModelScope.launch {
            // Answers that were still streaming when the process died stay in the DB;
            // mark them so the UI can say "abgebrochen" instead of pretending they are done.
            val stale = withContext(Dispatchers.IO) { runCatching { msgDao.markPartialsStale() }.getOrDefault(0) }
            if (stale > 0) Diag.log("Chat", "$stale abgebrochene Antworten markiert")
        }
        refreshInstalled()
        refreshStorage()
        _state.update { it.copy(thermal = Diag.thermalLabel(app)) }
    }

    // ---------------------------------------------------------------- chat list

    fun newChat() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val chat = ConversationEntity(
                id = UUID.randomUUID().toString(),
                title = "Neuer Chat",
                mode = _state.value.settings.defaultMode,
                createdAt = now,
                updatedAt = now,
            )
            convDao.upsert(chat)
            openChat(chat)
            _state.update { it.copy(screen = AppScreen.Chat) }
            applyPendingShare()
        }
    }

    fun selectChat(id: String) {
        viewModelScope.launch {
            convDao.get(id)?.let {
                openChat(it)
                _state.update { state -> state.copy(screen = AppScreen.Chat) }
            }
        }
    }

    private fun openChat(chat: ConversationEntity) {
        _state.update { it.copy(chat = chat, droppedTurns = 0) }
        live.value = null
        watchMessages(chat.id)
    }

    private fun watchMessages(chatId: String) {
        messageJob?.cancel()
        messageJob = viewModelScope.launch {
            msgDao.observe(chatId).collect { list ->
                stored.value = list
                publishMessages()
            }
        }
    }

    private fun publishMessages() {
        val base = stored.value
            .filter { it.kind != MessageKind.CONTINUE }
            .map { it.toUi() }
        val active = live.value
        _state.update {
            it.copy(messages = if (active == null) base else base + active.toUi())
        }
    }

    fun deleteChat(id: String) {
        viewModelScope.launch {
            val chat = convDao.get(id)
            val messages = withContext(Dispatchers.IO) { msgDao.list(id) }
            msgDao.clear(id)
            convDao.delete(id)
            backends.keys.filter { it.startsWith("$id|") }.forEach { backends.remove(it) }
            if (chat != null) {
                lastDeleted = chat to messages
                _state.update { it.copy(undoAvailable = true) }
            }
            if (_state.value.chat?.id == id) {
                _state.update { it.copy(chat = null, messages = emptyList(), droppedTurns = 0) }
                stored.value = emptyList()
            }
            sweepImages()
        }
    }

    fun undoDelete() {
        val (chat, messages) = lastDeleted ?: return
        lastDeleted = null
        viewModelScope.launch {
            convDao.upsert(chat)
            messages.forEach { msgDao.upsert(it) }
            _state.update { it.copy(undoAvailable = false, notice = "»${chat.title}« ist zurück.") }
            openChat(chat)
        }
    }

    fun dismissUndo() {
        lastDeleted = null
        _state.update { it.copy(undoAvailable = false) }
    }

    // ---------------------------------------------------------------- input

    fun updateInput(value: String) = _state.update { it.copy(input = value) }

    fun attach(uri: Uri) {
        viewModelScope.launch {
            val current = _state.value.attachments
            if (current.size >= LocalEngine.MAX_IMAGES) {
                _state.update { it.copy(notice = "Mehr als ${LocalEngine.MAX_IMAGES} Bilder passen nicht in eine Anfrage.") }
                return@launch
            }
            runCatching { withContext(Dispatchers.IO) { ImagePreprocessor.prepare(getApplication(), uri) } }
                .onSuccess { prepared ->
                    _state.update { it.copy(attachments = (it.attachments + prepared).take(LocalEngine.MAX_IMAGES), notice = null) }
                }
                .onFailure { error ->
                    _state.update { it.copy(notice = "Bild konnte nicht geladen werden: ${error.message}") }
                }
        }
    }

    /** Camera/gallery/PDF pages all funnel through here. */
    fun attachAll(uris: List<Uri>) {
        uris.take(LocalEngine.MAX_IMAGES).forEach { attach(it) }
    }

    fun removeAttachment(index: Int) {
        val current = _state.value.attachments
        if (index !in current.indices) return
        val removed = current[index]
        _state.update { it.copy(attachments = current.filterIndexed { i, _ -> i != index }) }
        runCatching { removed.file.delete() }
    }

    fun clearAttachments() {
        _state.value.attachments.forEach { runCatching { it.file.delete() } }
        _state.update { it.copy(attachments = emptyList()) }
    }

    fun setScreen(screen: AppScreen) = _state.update { it.copy(screen = screen) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun showNotice(text: String) = _state.update { it.copy(notice = text) }

    /** Renders the first pages of a PDF and attaches them as images. */
    fun attachPdf(uri: Uri) {
        viewModelScope.launch {
            val pages = runCatching {
                withContext(Dispatchers.IO) {
                    ImagePreprocessor.preparePdf(getApplication(), uri, LocalEngine.MAX_IMAGES)
                }
            }
            pages.onSuccess { rendered ->
                val room = LocalEngine.MAX_IMAGES - _state.value.attachments.size
                val take = rendered.take(room)
                rendered.drop(room).forEach { runCatching { it.file.delete() } }
                if (take.isEmpty()) {
                    _state.update { it.copy(notice = "Es passen keine weiteren Bilder in die Anfrage.") }
                    return@onSuccess
                }
                _state.update {
                    it.copy(
                        attachments = (it.attachments + take).take(LocalEngine.MAX_IMAGES),
                        notice = "PDF: ${take.size} Seite(n) angehängt.",
                    )
                }
            }.onFailure { error ->
                _state.update { it.copy(notice = "PDF konnte nicht gelesen werden: ${error.message}") }
            }
        }
    }

    fun setMode(modeKey: String) {
        val chat = _state.value.chat ?: return
        viewModelScope.launch {
            convDao.upsert(chat.copy(mode = modeKey, updatedAt = System.currentTimeMillis()))
            graph.localEngine.invalidateConversation()
            _state.update { it.copy(chat = chat.copy(mode = modeKey)) }
        }
    }

    // ---------------------------------------------------------------- sharing in

    /** Text or image handed over by another app via ACTION_SEND / ACTION_PROCESS_TEXT. */
    fun acceptShared(text: String?, image: Uri?) {
        if (text.isNullOrBlank() && image == null) return
        pendingShareText = text?.takeIf { it.isNotBlank() }
        pendingShareImage = image
        if (_state.value.chat == null && _state.value.screen == AppScreen.Chat) {
            newChat()
        } else {
            applyPendingShare()
        }
    }

    private fun applyPendingShare() {
        pendingShareText?.let { _state.update { state -> state.copy(input = it) } }
        pendingShareText = null
        pendingShareImage?.let { uri ->
            pendingShareImage = null
            attach(uri)
        }
    }

    // ---------------------------------------------------------------- sending

    fun send() {
        val snapshot = _state.value
        if (snapshot.busy) return
        val prompt = snapshot.input.trim()
        val attachments = snapshot.attachments
        if (prompt.isEmpty() && attachments.isEmpty()) return

        viewModelScope.launch {
            val chat = snapshot.chat ?: run {
                val now = System.currentTimeMillis()
                val created = ConversationEntity(
                    id = UUID.randomUUID().toString(),
                    title = "Neuer Chat",
                    mode = snapshot.settings.defaultMode,
                    createdAt = now,
                    updatedAt = now,
                )
                convDao.upsert(created)
                openChat(created)
                created
            }

            val mode = ModeRef.parse(chat.mode)
            if (mode is ModeRef.Local && !graph.downloader.isInstalled(mode.model)) {
                _state.update {
                    it.copy(
                        notice = "${mode.model.label} ist noch nicht geladen – ab in den Markt.",
                        screen = AppScreen.Market,
                    )
                }
                return@launch
            }

            val history = stored.value
                .filter { it.kind != MessageKind.PARTIAL && it.kind != MessageKind.STALE }
                .map { Turn(it.role, it.text, ImageStore.decode(it.imagePath)) }
            // Turbo und die Text-Bundles haben keinen Vision-Backend; Bildteile dorthin
            // lassen den nativen Lader abbrechen. Also gar nicht erst mitschicken.
            val noVision = mode is ModeRef.Local && !mode.model.supportsVision
            if (noVision && attachments.isNotEmpty()) {
                val label = (mode as? ModeRef.Local)?.model?.label ?: "Dieses Modell"
                _state.update {
                    it.copy(notice = "$label versteht keine Fotos – die Bilder bleiben im Verlauf, gehen aber nicht ans Modell.")
                }
            }
            val userText = prompt.ifBlank { "Was ist auf dem Bild?" }
            val now = System.currentTimeMillis()
            val userMessage = MessageEntity(
                id = UUID.randomUUID().toString(),
                conversationId = chat.id,
                role = "user",
                text = userText,
                imagePath = ImageStore.encode(attachments.map { it.file.absolutePath }),
                createdAt = now,
            )
            msgDao.upsert(userMessage)
            if (chat.title == "Neuer Chat") {
                val title = userText.take(38).let { if (it.length == 38) "$it…" else it }
                convDao.rename(chat.id, title, now)
            } else {
                convDao.rename(chat.id, chat.title, now)
            }

            startGeneration(
                chat = chat,
                mode = mode,
                prompt = userText,
                images = if (noVision) emptyList() else attachments.map { it.pngBytes },
                history = history,
            )
            _state.update { it.copy(input = "", attachments = emptyList()) }
        }
    }

    /**
     * Continues an answer that hit the output limit. The instruction is stored as a
     * [MessageKind.CONTINUE] row, so a later re-seed still knows why the text goes on.
     */
    fun continueAnswer() {
        val snapshot = _state.value
        if (snapshot.busy) return
        val chat = snapshot.chat ?: return
        val mode = ModeRef.parse(chat.mode)
        if (mode is ModeRef.Local && !graph.downloader.isInstalled(mode.model)) {
            _state.update { it.copy(notice = "${mode.model.label} ist noch nicht geladen.", screen = AppScreen.Market) }
            return
        }
        viewModelScope.launch {
            val history = stored.value
                .filter { it.kind != MessageKind.PARTIAL && it.kind != MessageKind.STALE }
                .map { Turn(it.role, it.text, ImageStore.decode(it.imagePath)) }
            msgDao.upsert(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    conversationId = chat.id,
                    role = "user",
                    text = CONTINUE_PROMPT,
                    createdAt = System.currentTimeMillis(),
                    kind = MessageKind.CONTINUE,
                ),
            )
            startGeneration(chat, mode, CONTINUE_PROMPT, emptyList(), history)
        }
    }

    private suspend fun startGeneration(
        chat: ConversationEntity,
        mode: ModeRef,
        prompt: String,
        images: List<ByteArray>,
        history: List<Turn>,
    ) {
        val liveId = UUID.randomUUID().toString()
        live.value = Live(liveId, "", "", false)
        publishMessages()
        _state.update { it.copy(busy = true, status = "Starte …", liveTps = null, contextTokens = null) }
        GenerationService.start(getApplication(), if (mode is ModeRef.Local) mode.model.label else "API")
        generate(chat, mode, prompt, images, history, liveId)
    }

    private suspend fun generate(
        chat: ConversationEntity,
        mode: ModeRef,
        prompt: String,
        images: List<ByteArray>,
        history: List<Turn>,
        liveId: String,
    ) {
        val settings = _state.value.settings
        val textBuffer = StringBuilder()
        val thoughtBuffer = StringBuilder()

        fun push() {
            live.value = Live(liveId, textBuffer.toString(), thoughtBuffer.toString(), false)
            publishMessages()
        }

        generationJob = viewModelScope.launch {
            try {
                val backend = backendFor(chat, mode, settings)
                val budgeted = HistoryBudget.trim(history, settings.systemPrompt)
                _state.update { it.copy(droppedTurns = budgeted.dropped) }
                if (budgeted.wasTrimmed) {
                    Diag.log("Kontext", "${budgeted.dropped} ältere Nachrichten passen nicht mehr ins Fenster")
                }
                backend.prepare(budgeted.kept) { status -> _state.update { it.copy(status = status) } }
                _state.update { it.copy(status = null) }

                var firstChunkAt = 0L
                var chunks = 0
                var lastPush = 0L
                var lastCheckpoint = 0L
                backend.send(prompt, images).collect { chunk ->
                    val now = System.currentTimeMillis()
                    when (chunk) {
                        is Chunk.Text -> {
                            textBuffer.append(chunk.value)
                            chunks++
                            if (firstChunkAt == 0L) firstChunkAt = now
                            val elapsed = now - firstChunkAt
                            if (elapsed > 250) {
                                _state.update { it.copy(liveTps = chunks * 1000.0 / elapsed) }
                            }
                            if (now - lastPush > 80) {
                                lastPush = now
                                push()
                            }
                            if (now - lastCheckpoint > 1200) {
                                lastCheckpoint = now
                                checkpoint(liveId, chat.id, textBuffer, thoughtBuffer)
                            }
                        }
                        is Chunk.Thought -> {
                            thoughtBuffer.append(chunk.value)
                            push()
                        }
                        Chunk.End -> Unit
                    }
                }
                finish(liveId, chat.id, textBuffer.toString(), thoughtBuffer.toString(), false)
            } catch (cancel: CancellationException) {
                finish(liveId, chat.id, textBuffer.toString(), thoughtBuffer.toString(), false)
                throw cancel
            } catch (error: Throwable) {
                val message = (error as? BackendException)?.message
                    ?: error.message
                    ?: "Unbekannter Fehler bei der Antwort."
                Diag.error("Chat", "Antwort fehlgeschlagen", error)
                _state.update { it.copy(notice = message) }
                finish(liveId, chat.id, message, "", true)
            } finally {
                live.value = null
                GenerationService.stop(getApplication())
                _state.update {
                    it.copy(
                        busy = false,
                        status = null,
                        liveTps = null,
                        contextTokens = graph.localEngine.tokenCount(),
                        thermal = Diag.thermalLabel(getApplication()),
                    )
                }
                publishMessages()
            }
        }
    }

    /** Keeps a half-finished answer on disk so a process death does not lose it. */
    private suspend fun checkpoint(
        liveId: String,
        chatId: String,
        text: StringBuilder,
        thinking: StringBuilder,
    ) {
        if (text.isEmpty()) return
        runCatching {
            msgDao.upsert(
                MessageEntity(
                    id = liveId,
                    conversationId = chatId,
                    role = "model",
                    text = text.toString(),
                    thinking = thinking.toString().ifBlank { null },
                    createdAt = System.currentTimeMillis(),
                    kind = MessageKind.PARTIAL,
                ),
            )
        }
    }

    private suspend fun finish(
        liveId: String,
        chatId: String,
        text: String,
        thinking: String,
        error: Boolean,
    ) {
        if (text.isBlank() && thinking.isBlank()) return
        msgDao.upsert(
            MessageEntity(
                id = liveId,
                conversationId = chatId,
                role = "model",
                text = text,
                thinking = thinking.ifBlank { null },
                createdAt = System.currentTimeMillis(),
                error = error,
                kind = MessageKind.NORMAL,
            ),
        )
    }

    private suspend fun backendFor(
        chat: ConversationEntity,
        mode: ModeRef,
        settings: AppSettings,
    ): ChatBackend {
        val cacheKey = "${chat.id}|${mode.key}"
        backends[cacheKey]?.let { return it }
        val backend: ChatBackend = when (mode) {
            is ModeRef.Local -> LocalBackend(
                engine = graph.localEngine,
                model = mode.model,
                chatKey = cacheKey,
                useGpu = settings.useGpu,
                systemPrompt = settings.systemPrompt,
                temperature = settings.temperature,
                imageDetail = settings.imageDetail,
                thinkingTokens = if (settings.thinking && mode.model.supportsThinking) 512 else null,
            )

            is ModeRef.Remote -> {
                val connection = connDao.get(mode.connectionId)
                    ?: throw BackendException("Verbindung wurde gelöscht.")
                RemoteBackend(
                    connection = connection,
                    apiKey = graph.secrets.get(connection.keyId),
                    systemPrompt = settings.systemPrompt,
                    temperature = settings.temperature,
                )
            }
        }
        backends[cacheKey] = backend
        return backend
    }

    fun stop() {
        val chatId = _state.value.chat?.id
        if (chatId != null) {
            backends.keys.filter { it.startsWith("$chatId|") }.forEach { key ->
                backends.remove(key)?.cancel()
            }
        }
        graph.localEngine.invalidateConversation()
        generationJob?.cancel()
        Speaker.stop()
    }

    fun regenerate() {
        val chat = _state.value.chat ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            val list = msgDao.list(chat.id)
            val lastUser = list.lastOrNull { it.role == "user" } ?: return@launch
            list.filter { it.createdAt >= lastUser.createdAt && it.id != lastUser.id }
                .forEach { msgDao.delete(it.id) }
            val history = list.filter { it.createdAt < lastUser.createdAt }
                .filter { it.kind != MessageKind.PARTIAL && it.kind != MessageKind.STALE }
                .map { Turn(it.role, it.text, ImageStore.decode(it.imagePath)) }
            val images = withContext(Dispatchers.IO) {
                ImageStore.decode(lastUser.imagePath).mapNotNull { path ->
                    runCatching { File(path).takeIf { it.isFile }?.readBytes() }.getOrNull()
                }
            }
            val regenMode = ModeRef.parse(chat.mode)
            val usable = if (regenMode is ModeRef.Local && !regenMode.model.supportsVision) emptyList() else images
            startGeneration(chat, regenMode, lastUser.text, usable, history)
        }
    }

    // ---------------------------------------------------------------- models

    fun refreshInstalled() {
        val map = LocalModel.entries.associate { it.id to graph.downloader.isInstalled(it) }
        _state.update { it.copy(installed = map) }
        refreshStorage()
    }

    private fun refreshStorage() {
        _state.update { it.copy(freeBytes = graph.downloader.freeBytes()) }
    }

    fun download(model: LocalModel) {
        val active = _state.value.downloads[model.id]
        if (active is DownloadState.Progress || active is DownloadState.Verifying) return
        if (!graph.downloader.hasRoomFor(model)) {
            val free = graph.downloader.freeBytes() / (1024 * 1024)
            _state.update { it.copy(notice = "Zu wenig Speicher: ${free} MB frei.") }
            return
        }
        Diag.log("Download", "${model.label} angefordert")
        ModelDownloadService.start(getApplication(), model)
    }

    fun cancelDownload() {
        ModelDownloadService.stop(getApplication())
        DownloadBus.clearAll()
        _state.update { it.copy(notice = "Download gestoppt (wird beim nächsten Start fortgesetzt).") }
    }

    fun verifyModel(model: LocalModel) {
        if (_state.value.integrity[model.id] == "prüfe …") return
        viewModelScope.launch {
            _state.update { it.copy(integrity = it.integrity + (model.id to "prüfe …")) }
            val ok = graph.downloader.verify(model) { fraction ->
                _state.update {
                    it.copy(integrity = it.integrity + (model.id to "${(fraction * 100).toInt()} %"))
                }
            }
            _state.update {
                it.copy(
                    integrity = it.integrity + (model.id to if (ok) "geprüft" else "beschädigt"),
                    notice = if (ok) "${model.label}: Prüfsumme stimmt." else "${model.label}: Datei beschädigt – bitte löschen und neu laden.",
                )
            }
        }
    }

    fun runSelfTest() {
        if (_state.value.selfTestRunning) return
        val raw = _state.value.settings.defaultMode.removePrefix("local:")
        val model = LocalModel.fromId(raw) ?: LocalModel.FAST
        viewModelScope.launch {
            _state.update { it.copy(selfTestRunning = true, selfTest = null) }
            val result = graph.localEngine.selfTest(model, _state.value.settings.useGpu) { status ->
                _state.update { it.copy(status = status) }
            }
            _state.update {
                it.copy(selfTestRunning = false, selfTest = result, status = null, thermal = Diag.thermalLabel(getApplication()))
            }
        }
    }

    fun resetContext() {
        graph.localEngine.invalidateConversation()
        _state.update {
            it.copy(
                contextTokens = null,
                droppedTurns = 0,
                notice = "Kontext geleert – der Verlauf bleibt sichtbar, das Modell startet frisch.",
            )
        }
    }

    fun deleteModel(model: LocalModel) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.downloader.delete(model) }
            graph.localEngine.invalidateConversation()
            refreshInstalled()
        }
    }

    // ---------------------------------------------------------------- connections

    fun addConnection(label: String, baseUrl: String, modelId: String, apiKey: String) {
        viewModelScope.launch {
            val id = UUID.randomUUID().toString()
            val keyId = if (apiKey.isBlank()) "" else "conn-$id"
            if (keyId.isNotEmpty()) graph.secrets.put(keyId, apiKey)
            connDao.upsert(
                ConnectionEntity(
                    id = id,
                    label = label.ifBlank { "Eigener Endpoint" },
                    baseUrl = baseUrl.trim(),
                    modelId = modelId.trim(),
                    keyId = keyId,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            _state.update { it.copy(notice = "$label hinzugefügt.") }
        }
    }

    fun deleteConnection(id: String) {
        viewModelScope.launch {
            connDao.get(id)?.let { connection ->
                if (connection.keyId.isNotEmpty()) graph.secrets.remove(connection.keyId)
                connDao.delete(id)
            }
        }
    }

    fun testConnection(id: String) {
        viewModelScope.launch {
            val connection = connDao.get(id) ?: return@launch
            _state.update { it.copy(probe = it.probe + (id to "prüfe …")) }
            val result = RemoteBackend.probe(connection, graph.secrets.get(connection.keyId))
            val text = result.fold(
                onSuccess = { ms -> "erreichbar · ${ms} ms" },
                onFailure = { error -> error.message ?: "nicht erreichbar" },
            )
            _state.update { it.copy(probe = it.probe + (id to text)) }
        }
    }

    // ---------------------------------------------------------------- export / import

    /** Writes the chat as Markdown and opens the share sheet. */
    fun shareChat(chatId: String) {
        viewModelScope.launch {
            val chat = convDao.get(chatId) ?: return@launch
            val messages = msgDao.list(chatId)
            val file = withContext(Dispatchers.IO) { writeMarkdown(chat, messages) }
            if (file == null) {
                _state.update { it.copy(notice = "Export fehlgeschlagen.") }
                return@launch
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(
                getApplication(),
                "${getApplication<Application>().packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, chat.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            getApplication<Application>().startActivity(
                Intent.createChooser(intent, "Chat exportieren").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            _state.update { it.copy(notice = "Chat als Markdown exportiert.") }
        }
    }

    fun exportAll() {
        viewModelScope.launch {
            val chats = convDao.all()
            val all = withContext(Dispatchers.IO) {
                runCatching {
                    val root = JSONObject()
                    root.put("version", 1)
                    root.put("exportedAt", System.currentTimeMillis())
                    val array = JSONArray()
                    chats.forEach { chat ->
                        val messages = msgDao.list(chat.id)
                        val chatJson = JSONObject()
                        chatJson.put("title", chat.title)
                        chatJson.put("mode", chat.mode)
                        chatJson.put("createdAt", chat.createdAt)
                        val messageArray = JSONArray()
                        messages.filter { it.kind != MessageKind.CONTINUE }.forEach { message ->
                            messageArray.put(
                                JSONObject()
                                    .put("role", message.role)
                                    .put("text", message.text)
                                    .put("createdAt", message.createdAt),
                            )
                        }
                        chatJson.put("messages", messageArray)
                        array.put(chatJson)
                    }
                    root.put("chats", array)
                    val dir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.GERMANY).format(Date())
                    File(dir, "komet-$stamp.json").also { it.writeText(root.toString(2)) }
                }.getOrNull()
            }
            if (all == null) {
                _state.update { it.copy(notice = "Export fehlgeschlagen.") }
                return@launch
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(
                getApplication(),
                "${getApplication<Application>().packageName}.fileprovider",
                all,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            getApplication<Application>().startActivity(
                Intent.createChooser(intent, "Alle Chats exportieren").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun importJson(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = getApplication<Application>().contentResolver
                        .openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Datei leer")
                    val root = JSONObject(text)
                    val chats = root.optJSONArray("chats") ?: error("Kein Komet-Export")
                    var chatCount = 0
                    var messageCount = 0
                    for (c in 0 until chats.length()) {
                        val chatJson = chats.optJSONObject(c) ?: continue
                        val now = System.currentTimeMillis()
                        val chat = ConversationEntity(
                            id = UUID.randomUUID().toString(),
                            title = chatJson.optString("title", "Import"),
                            mode = chatJson.optString("mode", "local:FAST"),
                            createdAt = chatJson.optLong("createdAt", now),
                            updatedAt = now,
                        )
                        convDao.upsert(chat)
                        chatCount++
                        val messages = chatJson.optJSONArray("messages") ?: JSONArray()
                        var offset = 0L
                        for (m in 0 until messages.length()) {
                            val messageJson = messages.optJSONObject(m) ?: continue
                            val body = messageJson.optString("text", "")
                            if (body.isBlank()) continue
                            msgDao.upsert(
                                MessageEntity(
                                    id = UUID.randomUUID().toString(),
                                    conversationId = chat.id,
                                    role = messageJson.optString("role", "user"),
                                    text = body,
                                    createdAt = messageJson.optLong("createdAt", now + offset),
                                ),
                            )
                            offset += 1
                            messageCount++
                        }
                    }
                    chatCount to messageCount
                }
            }
            result.fold(
                onSuccess = { (chats, messages) ->
                    _state.update { it.copy(notice = "$chats Chats mit $messages Nachrichten importiert.") }
                },
                onFailure = { error ->
                    _state.update { it.copy(notice = "Import fehlgeschlagen: ${error.message}") }
                },
            )
        }
    }

    private fun writeMarkdown(chat: ConversationEntity, messages: List<MessageEntity>): File? = runCatching {
        val dir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
        val safeTitle = chat.title.replace(Regex("[^A-Za-z0-9äöüÄÖÜß _-]"), "").take(40).ifBlank { "chat" }
        val file = File(dir, "$safeTitle.md")
        val stamp = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
        buildString {
            appendLine("# ${chat.title}")
            appendLine()
            appendLine("_${chat.mode} · exportiert ${stamp.format(Date())}_")
            appendLine()
            messages.filter { it.kind != MessageKind.CONTINUE && it.kind != MessageKind.PARTIAL }.forEach { message ->
                val who = when (message.role) {
                    "user" -> "Du"
                    "system" -> "System"
                    else -> "Komet"
                }
                appendLine("**$who:**")
                appendLine()
                appendLine(message.text)
                if (message.imagePaths().isNotEmpty()) {
                    appendLine()
                    appendLine("_[${message.imagePaths().size} Bild(er) nicht exportiert]_")
                }
                appendLine()
            }
        }.also { file.writeText(it) }
        file
    }.getOrNull()

    // ---------------------------------------------------------------- settings

    fun setDefaultMode(mode: String) = viewModelScope.launch { graph.settings.setDefaultMode(mode) }
    fun setTemperature(value: Float) = viewModelScope.launch { graph.settings.setTemperature(value) }
    fun setSystemPrompt(value: String) = viewModelScope.launch { graph.settings.setSystemPrompt(value) }
    fun setImageDetail(value: Int) = viewModelScope.launch { graph.settings.setImageDetail(value) }
    fun setUseGpu(value: Boolean) = viewModelScope.launch { graph.settings.setUseGpu(value) }
    fun setThinking(value: Boolean) = viewModelScope.launch { graph.settings.setThinking(value) }
    fun setAppLock(value: Boolean) = viewModelScope.launch { graph.settings.setAppLock(value) }

    // ---------------------------------------------------------------- housekeeping

    /** Deletes image files that no message references any more. */
    private fun sweepImages() {
        viewModelScope.launch {
            val referenced = withContext(Dispatchers.IO) {
                runCatching { msgDao.allImagePaths() }.getOrDefault(emptyList())
                    .flatMap { ImageStore.decode(it) }
                    .toSet()
            }
            withContext(Dispatchers.IO) { ImageStore.sweep(getApplication(), referenced) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        backends.values.forEach { runCatching { it.close() } }
        graph.localEngine.close()
        GenerationService.stop(getApplication())
    }

    companion object {
        const val CONTINUE_PROMPT = "Fahre direkt fort, wo du aufgehört hast. Wiederhole nichts."
    }
}

private fun MessageEntity.imagePaths(): List<String> = ImageStore.decode(imagePath)

private fun MessageEntity.toUi() = UiMessage(
    id = id,
    role = role,
    text = text,
    imagePaths = imagePaths(),
    thinking = thinking,
    streaming = false,
    error = error,
    incomplete = kind == MessageKind.STALE,
    kind = kind,
)

private fun ChatViewModel.Live.toUi() = UiMessage(
    id = id,
    role = "model",
    text = text,
    thinking = thinking.ifBlank { null },
    streaming = true,
    error = error,
    incomplete = incomplete,
)
