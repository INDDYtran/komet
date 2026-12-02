package de.komet.chat.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import de.komet.chat.util.Diag

/**
 * Blocks the app until the device owner authenticates. The chat database and the
 * attachments are plain files, so this is the lock that actually matters on a shared
 * phone: without it anyone who picks up the unlocked device can read every chat.
 */
@Composable
fun AppLock(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun prompt() {
        val host = activity ?: run {
            problem = "Entsperren braucht eine FragmentActivity."
            return
        }
        val manager = BiometricManager.from(host)
        val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
            problem = "Keine Bildschirmsperre eingerichtet – App-Sperre wird übersprungen."
            onUnlocked()
            return
        }
        working = true
        val executor = ContextCompat.getMainExecutor(host)
        val prompt = BiometricPrompt(
            host,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    working = false
                    onUnlocked()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    working = false
                    problem = errString.toString()
                    Diag.log("Sperre", "Entsperren abgebrochen: $errString")
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Komet gesperrt")
                .setSubtitle("Chats liegen nur auf diesem Gerät")
                .setAllowedAuthenticators(allowed)
                .build(),
        )
    }

    LaunchedEffect(Unit) { prompt() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Komet.Ink)
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Komet", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Gesperrt. Deine Chats bleiben auf diesem Gerät.",
            style = MaterialTheme.typography.bodyMedium,
            color = Komet.Muted,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        if (working) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Komet.Accent, strokeWidth = 2.dp)
        } else {
            TextButton(onClick = { prompt() }) { Text("Entsperren", color = Komet.Accent) }
        }
        problem?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = Komet.Muted,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}
