package de.komet.chat.ui

import android.app.Application
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.komet.chat.KometApp
import de.komet.chat.data.AppSettings
import de.komet.chat.data.ConnectionEntity
import de.komet.chat.data.ConversationEntity
import de.komet.chat.data.MessageEntity
import de.komet.chat.llm.BackendException
import de.komet.chat.llm.ChatBackend
import de.komet.chat.llm.Chunk
import de.komet.chat.llm.DownloadBus
import de.komet.chat.llm.DownloadState
import de.komet.chat.llm.LocalEngine
import de.komet.chat.llm.ModelDownloadService
import de.komet.chat.llm.SelfTestResult
import de.komet.chat.util.Diag
import de.komet.chat.llm.ImagePreprocessor
import de.komet.chat.llm.LocalBackend
import de.komet.chat.llm.LocalModel
import de.komet.chat.llm.ModeRef
import de.komet.chat.llm.RemoteBackend
import de.komet.chat.llm.Turn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class AppScreen { Chat, Market, Settings, Diagnostics }

data class UiMessage(
    val id: String,
    val role: String,
    val text: String,
    val imagePath: String?,
    val thinking: String?,
    val streaming: Boolean = false,
    val error: Boolean = false,
)

data class UiState(
    val screen: AppScreen = AppScreen.Chat,
    val chats: List<ConversationEntity> = emptyList(),
    val chat: ConversationEntity? = null,
    val messages: List<UiMessage> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val connections: List<ConnectionEntity> = emptyList(),
    val input: String = "",
    val attachment: ImagePreprocessor.Prepared? = null,
    val busy: Boolean = false,
    val status: String? = null,
    val notice: String? = null,
    val installed: Map<String, Boolean> = emptyMap(),
    val downloads: Map<String, DownloadState> = emptyMap(),
    val probe: Map<String, String> = emptyMap(),
    val selfTest: SelfTestResult? = null,
    val selfTestRunning: Boolean = false,
    val contextTokens: Int? = null,
    val contextLimit: Int = LocalEngine.CONTEXT_TOKENS,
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

    internal data class Live(val id: String, val text: String, val thinking: String, val error: Boolean)

    init {
        viewModelScope.launch {
            graph.settings.flow.collect { settings ->
                _state.update { it.copy(settings = settings) }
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
        refreshInstalled()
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
        _state.update { it.copy(chat = chat) }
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
        val base = stored.value.map { it.toUi() }
        val active = live.value
        _state.update {
            it.copy(messages = if (active == null) base else base + active.toUi())
        }
    }

    fun deleteChat(id: String) {
        viewModelScope.launch {
            msgDao.clear(id)
            convDao.delete(id)
            backends.keys.filter { it.startsWith("$id|") }.forEach { backends.remove(it) }
            if (_state.value.chat?.id == id) {
                _state.update { it.copy(chat = null, messages = emptyList()) }
                stored.value = emptyList()
            }
        }
    }

    // ---------------------------------------------------------------- input

    fun updateInput(value: String) = _state.update { it.copy(input = value) }

    fun attach(uri: Uri) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { ImagePreprocessor.prepare(getApplication(), uri) } }
                .onSuccess { prepared ->
                    _state.update { it.copy(attachment = prepared, notice = null) }
                }
                .onFailure { error ->
                    _state.update { it.copy(notice = "Bild konnte nicht geladen werden: ${error.message}") }
                }
        }
    }

    fun clearAttachment() = _state.update { it.copy(attachment = null) }

    fun setScreen(screen: AppScreen) = _state.update { it.copy(screen = screen) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun setMode(modeKey: String) {
        val chat = _state.value.chat ?: return
        viewModelScope.launch {
            convDao.upsert(chat.copy(mode = modeKey, updatedAt = System.currentTimeMillis()))
            graph.localEngine.invalidateConversation()
            _state.update { it.copy(chat = chat.copy(mode = modeKey)) }
        }
    }

    // ---------------------------------------------------------------- sending

    fun send() {
        val snapshot = _state.value
        if (snapshot.busy) return
        val prompt = snapshot.input.trim()
        val attachment = snapshot.attachment
        if (prompt.isEmpty() && attachment == null) return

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

            val history = stored.value.map { Turn(it.role, it.text, it.imagePath != null) }
            val userText = prompt.ifBlank { "Was ist auf dem Bild?" }
            val now = System.currentTimeMillis()
            val userMessage = MessageEntity(
                id = UUID.randomUUID().toString(),
                conversationId = chat.id,
                role = "user",
                text = userText,
                imagePath = attachment?.file?.absolutePath,
                createdAt = now,
            )
            msgDao.upsert(userMessage)
            if (chat.title == "Neuer Chat") {
                val title = userText.take(38).let { if (it.length == 38) "$it…" else it }
                convDao.rename(chat.id, title, now)
            } else {
                convDao.rename(chat.id, chat.title, now)
            }

            val liveId = UUID.randomUUID().toString()
            live.value = Live(liveId, "", "", false)
            publishMessages()
            _state.update {
                it.copy(input = "", attachment = null, busy = true, status = "Starte …")
            }

            generate(chat, mode, userText, attachment, history, liveId)
        }
    }

    private suspend fun generate(
        chat: ConversationEntity,
        mode: ModeRef,
        prompt: String,
        attachment: ImagePreprocessor.Prepared?,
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
                backend.prepare(history) { status -> _state.update { it.copy(status = status) } }
                _state.update { it.copy(status = null) }

                backend.send(prompt, attachment?.pngBytes).collect { chunk ->
                    when (chunk) {
                        is Chunk.Text -> {
                            textBuffer.append(chunk.value)
                            push()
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
                _state.update {
                    it.copy(busy = false, status = null, contextTokens = graph.localEngine.tokenCount())
                }
                publishMessages()
            }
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
                thinkingTokens = if (settings.thinking) 512 else null,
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
                .map { Turn(it.role, it.text, it.imagePath != null) }
            val prepared = lastUser.imagePath?.let { path ->
                withContext(Dispatchers.IO) {
                    val file = File(path)
                    if (!file.exists()) return@withContext null
                    val bitmap = BitmapFactory.decodeFile(path) ?: return@withContext null
                    ImagePreprocessor.Prepared(
                        pngBytes = file.readBytes(),
                        file = file,
                        width = bitmap.width,
                        height = bitmap.height,
                    ).also { bitmap.recycle() }
                }
            }
            val liveId = UUID.randomUUID().toString()
            live.value = Live(liveId, "", "", false)
            publishMessages()
            _state.update { it.copy(busy = true, status = "Starte …") }
            generate(chat, ModeRef.parse(chat.mode), lastUser.text, prepared, history, liveId)
        }
    }

    // ---------------------------------------------------------------- models

    fun refreshInstalled() {
        val map = LocalModel.entries.associate { it.id to graph.downloader.isInstalled(it) }
        _state.update { it.copy(installed = map) }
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
                it.copy(selfTestRunning = false, selfTest = result, status = null)
            }
        }
    }

    fun resetContext() {
        graph.localEngine.invalidateConversation()
        _state.update {
            it.copy(
                contextTokens = null,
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

    // ---------------------------------------------------------------- settings

    fun setDefaultMode(mode: String) = viewModelScope.launch { graph.settings.setDefaultMode(mode) }
    fun setTemperature(value: Float) = viewModelScope.launch { graph.settings.setTemperature(value) }
    fun setSystemPrompt(value: String) = viewModelScope.launch { graph.settings.setSystemPrompt(value) }
    fun setImageDetail(value: Int) = viewModelScope.launch { graph.settings.setImageDetail(value) }
    fun setUseGpu(value: Boolean) = viewModelScope.launch { graph.settings.setUseGpu(value) }
    fun setThinking(value: Boolean) = viewModelScope.launch { graph.settings.setThinking(value) }

    override fun onCleared() {
        super.onCleared()
        backends.values.forEach { runCatching { it.close() } }
        graph.localEngine.close()
    }
}

private fun MessageEntity.toUi() = UiMessage(
    id = id,
    role = role,
    text = text,
    imagePath = imagePath,
    thinking = thinking,
    streaming = false,
    error = error,
)

private fun ChatViewModel.Live.toUi() = UiMessage(
    id = id,
    role = "model",
    text = text,
    imagePath = null,
    thinking = thinking.ifBlank { null },
    streaming = true,
    error = error,
)
