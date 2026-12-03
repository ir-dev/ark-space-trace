package ark.spacetrace.app.feature.parent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.theme.LocalSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The adult gate. With no PIN yet: a grown-up answers a sum written in words, then sets a PIN.
 * With a PIN: the PIN opens the area; "Forgot the PIN?" goes back through the sum and sets a new
 * one (the PIN only guards this device's settings, so resetting it exposes nothing new).
 *
 * The unlocked state lives only in memory for this visit: leaving the parent area locks it again.
 */
@Composable
fun AdultGate(settings: Settings, onUnlocked: () -> Unit, onCancel: () -> Unit) {
    val repo = LocalContext.current.container.settings
    val scope = rememberCoroutineScope()
    val hasPin = settings.parentPinHash != null && settings.parentPinSalt != null
    var stage by rememberSaveable { mutableStateOf(if (hasPin) "pin" else "sum") }
    var challenge by remember { mutableStateOf(AdultGateLogic.newChallenge()) }
    var input by rememberSaveable { mutableStateOf("") }
    var newPin by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var failures by rememberSaveable { mutableIntStateOf(0) }
    var lockedUntil by rememberSaveable { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var busy by remember { mutableStateOf(false) }
    val p = LocalSpace.current

    LaunchedEffect(lockedUntil) {
        while (System.currentTimeMillis() < lockedUntil) { now = System.currentTimeMillis(); delay(1000) }
        now = System.currentTimeMillis()
    }
    val locked = now < lockedUntil

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        InfoCard(
            "For grown-ups",
            "This part of the app has settings, data details and links to websites. " +
                "It is a simple check to keep young explorers out, not a security lock.",
        )
        when (stage) {
            "pin" -> {
                Text("Enter your grown-up PIN.", style = MaterialTheme.typography.bodyLarge, color = p.text)
                OutlinedTextField(
                    value = input,
                    onValueChange = { v -> input = v.filter(Char::isDigit).take(6) },
                    label = { Text("PIN") },
                    singleLine = true,
                    enabled = !locked && !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrimaryButton("Open", enabled = !locked && !busy && input.length >= 4) {
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) { AdultGateLogic.verify(input, settings.parentPinSalt, settings.parentPinHash) }
                            busy = false
                            input = ""
                            if (ok) { failures = 0; onUnlocked() } else {
                                failures += 1
                                val wait = AdultGateLogic.lockoutMillis(failures)
                                if (wait > 0) { lockedUntil = System.currentTimeMillis() + wait; failures = 0 }
                                message = if (wait > 0) "Too many tries. Please wait a minute." else "That PIN did not match."
                            }
                        }
                    }
                    SecondaryButton("Cancel", onClick = onCancel)
                }
                SecondaryButton("Forgot the PIN?") { stage = "sum"; input = ""; message = null; challenge = AdultGateLogic.newChallenge() }
            }
            "sum" -> {
                Text("Write the answer in digits:", style = MaterialTheme.typography.bodyLarge, color = p.text)
                Text(challenge.words, style = MaterialTheme.typography.titleLarge, color = p.accent)
                OutlinedTextField(
                    value = input,
                    onValueChange = { v -> input = v.filter(Char::isDigit).take(3) },
                    label = { Text("Answer") },
                    singleLine = true,
                    enabled = !locked,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrimaryButton("Check", enabled = !locked && input.isNotEmpty()) {
                        if (input.toIntOrNull() == challenge.answer) {
                            stage = "set"; input = ""; message = null; failures = 0
                        } else {
                            failures += 1
                            val wait = AdultGateLogic.lockoutMillis(failures)
                            if (wait > 0) { lockedUntil = System.currentTimeMillis() + wait; failures = 0 }
                            message = if (wait > 0) "Too many tries. Please wait a minute." else "Not quite. Here is a new sum."
                            challenge = AdultGateLogic.newChallenge()
                            input = ""
                        }
                    }
                    SecondaryButton("Cancel", onClick = onCancel)
                }
            }
            "set" -> {
                Text(
                    "Choose a PIN of 4 to 6 digits. It is stored on this device only, as a one-way hash. " +
                        "If you forget it, you can set a new one after another sum.",
                    style = MaterialTheme.typography.bodyLarge, color = p.text,
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { v -> newPin = v.filter(Char::isDigit).take(6) },
                    label = { Text("New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { v -> input = v.filter(Char::isDigit).take(6) },
                    label = { Text("Type it again") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrimaryButton("Save PIN", enabled = !busy) {
                        when {
                            !AdultGateLogic.isValidPin(newPin) -> message = "Use 4 to 6 digits, not all the same."
                            newPin != input -> message = "The two PINs are different."
                            else -> {
                                busy = true
                                val pin = newPin
                                scope.launch {
                                    val salt = AdultGateLogic.newSalt()
                                    val hash = withContext(Dispatchers.Default) { AdultGateLogic.hash(pin, salt) }
                                    repo.update { it.copy(parentPinHash = hash, parentPinSalt = salt) }
                                    busy = false
                                    newPin = ""; input = ""
                                    onUnlocked()
                                }
                            }
                        }
                    }
                    SecondaryButton("Cancel", onClick = onCancel)
                }
            }
        }
        message?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = p.caution, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}
