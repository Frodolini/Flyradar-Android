package no.frodolini.flyradar.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import no.frodolini.flyradar.ki.KiAnswer
import no.frodolini.flyradar.ki.KiModel
import no.frodolini.flyradar.ki.KiPanel
import no.frodolini.flyradar.ki.KiSpeech
import no.frodolini.flyradar.ki.KiState
import no.frodolini.flyradar.ki.KiVoice
import no.frodolini.flyradar.ki.Speaker
import java.util.Locale

const val OPENROUTER_KEYS_URL = "https://openrouter.ai/settings/keys"

/** Det skjermen kan be KI-delen om. */
class KiActions(
    val onPlane: (String) -> Unit = {},
    val onSituation: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onSaveKey: (String) -> Unit = {},
    val onRemoveKey: () -> Unit = {},
    val onModel: (KiModel) -> Unit = {},
    val onVoice: (KiVoice) -> Unit = {},
    val onSpeak: () -> Unit = {},
)

/** Røysta i telefonen, berre laga når ho er vald. */
@Composable
private fun rememberPhoneSpeaker(): Speaker {
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Røysta skal tagne når vindauget blir lukka eller appen går i bakgrunnen
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) speaker.stop() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); speaker.close() }
    }
    return speaker
}

/** Svaret frå KI-en, med knapp for å få det lese høgt. */
@Composable
fun KiAnswerDialog(panel: KiPanel, ki: KiState, onSpeak: () -> Unit, onDismiss: () -> Unit) {
    val phone = if (ki.voice == KiVoice.PHONE) rememberPhoneSpeaker() else null
    val answer = panel.answer
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Lukk") } },
        dismissButton = when {
            answer !is KiAnswer.Done -> null
            phone == null -> {
                {
                    TextButton(onClick = onSpeak) {
                        Text(
                            when (ki.speech) {
                                KiSpeech.Loading -> "Avbryt"
                                KiSpeech.Playing -> "Stopp"
                                else -> "Les høgt"
                            }
                        )
                    }
                }
            }
            phone.ready -> {
                {
                    TextButton(onClick = { if (phone.speaking) phone.stop() else phone.speak(answer.text) }) {
                        Text(if (phone.speaking) "Stopp" else "Les høgt")
                    }
                }
            }
            else -> null
        },
        title = { Text(panel.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (answer) {
                    KiAnswer.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("KI-en ser på flydata …")
                    }
                    is KiAnswer.Failed -> Text(answer.message, color = MaterialTheme.colorScheme.error)
                    is KiAnswer.Done -> {
                        SelectionContainer { Text(answer.text, style = MaterialTheme.typography.bodyLarge) }
                        when (val s = ki.speech) {
                            KiSpeech.Loading -> {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Hentar røyst …", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            is KiSpeech.Failed -> {
                                Spacer(Modifier.height(8.dp))
                                Text(s.message, color = MaterialTheme.colorScheme.error)
                            }
                            else -> {}
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            listOfNotNull(answer.model.label, answer.costUsd?.let(::fmtUsd)).joinToString("  ·  ") +
                                (ki.voiceCostUsd?.let { "\nRøyst  ·  ${fmtUsd(it)}" } ?: "") +
                                "\nLaga av KI ut frå data i appen. Kan innehalde feil.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
    )
}

/** Nøkkel og modellval. Ein lagra nøkkel blir aldri vist igjen. */
@Composable
fun KiSettingsDialog(ki: KiState, actions: KiActions, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                if (key.isNotBlank()) actions.onSaveKey(key.trim())
                onDismiss()
            }) { Text(if (key.isBlank()) "Lukk" else "Lagre") }
        },
        dismissButton = if (ki.hasKey) {
            { TextButton(onClick = { key = ""; actions.onRemoveKey() }) { Text("Fjern nøkkelen") } }
        } else null,
        title = { Text("KI-innstillingar") },
        text = {
            KiSettingsForm(ki, key, onKey = { key = it }, onModel = actions.onModel, onVoice = actions.onVoice)
        },
    )
}

/** Innhaldet i KI-innstillingane. Eigen funksjon, for Robolectric klarer ikkje tekstfelt inne i ein dialog. */
@Composable
fun KiSettingsForm(
    ki: KiState, key: String,
    onKey: (String) -> Unit, onModel: (KiModel) -> Unit, onVoice: (KiVoice) -> Unit = {},
) {
    val uri = LocalUriHandler.current
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(
            if (ki.hasKey) "Nøkkel er lagra. Lim inn ein ny for å byte."
            else "Lim inn din eigen OpenRouter-nøkkel for å bruke KI.",
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = key,
            onValueChange = onKey,
            label = { Text("OpenRouter-nøkkel") },
            placeholder = { Text("sk-or-…") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { uri.openUri(OPENROUTER_KEYS_URL) }) { Text("Lag nøkkel hos OpenRouter") }
        Text("Modell", fontWeight = FontWeight.Bold)
        KiModel.entries.forEach { Choice(it.label, it.hint, it == ki.model) { onModel(it) } }
        Spacer(Modifier.height(8.dp))
        Text("Røyst til «Les høgt»", fontWeight = FontWeight.Bold)
        KiVoice.entries.forEach { Choice(it.label, it.hint, it == ki.voice) { onVoice(it) } }
        Spacer(Modifier.height(8.dp))
        Text(
            "Nøkkelen blir lagra kryptert på denne telefonen og berre send til OpenRouter. " +
                "Kvart svar og kvar opplesing blir trekt frå kreditten din der (bortsett frå røysta i telefonen), så set gjerne ei låg grense på nøkkelen.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Eitt val i ei liste, med ei kort forklaring under. */
@Composable
private fun Choice(label: String, hint: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(label)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun fmtUsd(usd: Double): String = "%.4f USD".format(Locale.ROOT, usd).replace('.', ',')
