package de.komet.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.komet.chat.data.ConversationEntity
import de.komet.chat.ui.AppLock
import de.komet.chat.ui.AppScreen
import de.komet.chat.ui.ChatScreen
import de.komet.chat.ui.ChatViewModel
import de.komet.chat.ui.DiagnosticsScreen
import de.komet.chat.ui.Komet
import de.komet.chat.ui.KometTheme
import de.komet.chat.ui.MarketScreen
import de.komet.chat.ui.SettingsScreen
import kotlinx.coroutines.launch

/**
 * FragmentActivity instead of ComponentActivity because the app lock uses
 * [androidx.biometric.BiometricPrompt], which needs a Fragment host.
 */
class MainActivity : FragmentActivity() {

    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KometTheme {
                AppRoot(vm)
            }
        }
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** Texts and photos shared from other apps land in the composer. */
    private fun handleShare(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                if (type.startsWith("image/")) {
                    vm.acceptShared(null, sharedImage(intent))
                } else {
                    vm.acceptShared(intent.getStringExtra(Intent.EXTRA_TEXT), null)
                }
            }
            Intent.ACTION_PROCESS_TEXT -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                vm.acceptShared(text, null)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun sharedImage(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
}

@Composable
private fun AppRoot(vm: ChatViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var unlocked by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            vm.dismissNotice()
        }
    }

    // Deleting a chat is undoable: the snackbar holds the only copy until it is dismissed.
    LaunchedEffect(state.undoAvailable) {
        if (!state.undoAvailable) return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message = "Chat gelöscht",
            actionLabel = "Rückgängig",
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.dismissUndo()
    }

    if (!state.settingsLoaded) {
        Box(Modifier.fillMaxSize().background(Komet.Ink))
        return
    }

    if (state.settings.appLock && !unlocked) {
        AppLock(onUnlocked = { unlocked = true })
        return
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            DrawerContent(
                chats = state.chats,
                activeId = state.chat?.id,
                onNewChat = {
                    vm.newChat()
                    scope.launch { drawer.close() }
                },
                onSelect = { id ->
                    vm.selectChat(id)
                    scope.launch { drawer.close() }
                },
                onDelete = vm::deleteChat,
                onExport = {
                    state.chat?.id?.let(vm::shareChat)
                    scope.launch { drawer.close() }
                },
                onMarket = {
                    vm.setScreen(AppScreen.Market)
                    scope.launch { drawer.close() }
                },
                onSettings = {
                    vm.setScreen(AppScreen.Settings)
                    scope.launch { drawer.close() }
                },
                onDiagnostics = {
                    vm.setScreen(AppScreen.Diagnostics)
                    scope.launch { drawer.close() }
                },
            )
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = Komet.Ink,
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (state.screen) {
                    AppScreen.Chat -> ChatScreen(
                        state = state,
                        vm = vm,
                        onMenu = { scope.launch { drawer.open() } },
                    )
                    AppScreen.Market -> MarketScreen(
                        state = state,
                        vm = vm,
                        onBack = { vm.setScreen(AppScreen.Chat) },
                    )
                    AppScreen.Settings -> SettingsScreen(
                        state = state,
                        vm = vm,
                        onBack = { vm.setScreen(AppScreen.Chat) },
                    )
                    AppScreen.Diagnostics -> DiagnosticsScreen(
                        state = state,
                        vm = vm,
                        onBack = { vm.setScreen(AppScreen.Chat) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerContent(
    chats: List<ConversationEntity>,
    activeId: String?,
    onNewChat: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onExport: () -> Unit,
    onMarket: () -> Unit,
    onSettings: () -> Unit,
    onDiagnostics: () -> Unit,
) {
    ModalDrawerSheet(
        drawerContainerColor = Komet.Surface,
        modifier = Modifier.width(300.dp),
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Komet", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onNewChat) {
                    Icon(Icons.Default.Add, contentDescription = "Neuer Chat", tint = Komet.Accent)
                }
            }

            Text(
                "Neuer Chat",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            )

            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                items(chats, key = { it.id }) { chat ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (chat.id == activeId) Komet.Raised else Komet.Surface)
                            .clickable { onSelect(chat.id) }
                            .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = chat.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onDelete(chat.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Löschen",
                                tint = Komet.Muted,
                            )
                        }
                    }
                }
            }

            Column(Modifier.padding(8.dp)) {
                if (activeId != null) DrawerAction("Chat exportieren", onExport)
                DrawerAction("Connection-Markt", onMarket)
                DrawerAction("Einstellungen", onSettings, icon = true)
                DrawerAction("Diagnose", onDiagnostics)
            }
        }
    }
}

@Composable
private fun DrawerAction(label: String, onClick: () -> Unit, icon: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        if (icon) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = Komet.Muted)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
