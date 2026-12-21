package com.appthere.loki.text

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.EngineException
import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf

/** The codes `loki-ffi` puts on the reply to opening a document that has a password. */
internal object EngineCode {
    const val PasswordRequired = "passwordRequired"
    const val WrongPassword = "wrongPassword"
}

/**
 * A document that is waiting for its password. [wrong] says the one just given was not it. A new ask is a new object,
 * even for the same file, so the dialog starts with an empty field each time.
 */
internal class PasswordAsk(val path: String, val wrong: Boolean = false) {
    /** The file's own name, for the dialog to say which file it is asking about. */
    val name: String get() = path.substringAfterLast('/').substringAfterLast('\\')
}

/** What the engine's refusal to open [path] asks of the person: the password, or again; null for any other refusal. */
internal fun passwordAskAfter(e: EngineException, path: String): PasswordAsk? = when (e.code) {
    EngineCode.PasswordRequired -> PasswordAsk(path)
    EngineCode.WrongPassword -> PasswordAsk(path, wrong = true)
    else -> null
}

internal fun wrongPasswordMessage(): String = tr("That password isn't right. Check it (passwords are case-sensitive) and try again.")

/**
 * Asks for the password of the document [ask] names. Enter opens it, Esc or Cancel gives up. A wrong password is said in
 * the dialog, as text and to a screen reader, and the field is empty again for the next try.
 */
@Composable
internal fun PasswordDialog(ask: PasswordAsk, onOpen: (String) -> Unit, onCancel: () -> Unit) {
    var secret by remember(ask) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(ask) { runCatching { focus.requestFocus() } }
    fun open() { if (secret.isNotEmpty()) onOpen(secret) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(tr("Password needed")) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(trf("{name} is protected with a password. Type it to open the file.", "name" to ask.name), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text(tr("Password")) },
                    singleLine = true,
                    isError = ask.wrong,
                    supportingText = if (ask.wrong) {
                        { Text(wrongPasswordMessage(), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                    } else null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { open() }),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(focus).semantics { password() }
                        .onPreviewKeyEvent { e ->
                            val enter = e.key == Key.Enter || e.key == Key.NumPadEnter
                            if (enter && e.type == KeyEventType.KeyDown) { open(); true } else false
                        },
                )
            }
        },
        confirmButton = { TextButton(enabled = secret.isNotEmpty(), onClick = { open() }) { Text(tr("Open")) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(tr("Cancel")) } },
    )
}
