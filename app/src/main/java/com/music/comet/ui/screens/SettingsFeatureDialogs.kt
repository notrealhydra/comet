package com.music.comet.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.comet.connect.LanConnect
import com.music.comet.data.listentogether.ListenTogether
import com.music.comet.data.listentogether.ServerUrlValidationResult
import com.music.comet.data.listentogether.health
import com.music.comet.data.proxy.ProxyConfig
import com.music.comet.data.proxy.ProxyProtocol
import com.music.comet.data.proxy.ProxyTester
import com.music.comet.data.proxy.ProxyValidationError
import com.music.comet.data.scrobbling.ResonanceManager
import com.music.comet.data.settings.AppSettings
import com.music.comet.playback.karaoke.KaraokeDevice
import com.music.comet.ui.components.IosSwitch
import com.music.comet.ui.player.KaraokeStatus
import com.music.comet.ui.player.KaraokeStem
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun ListenTogetherSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ListenTogether.state.collectAsStateWithLifecycle()
    val customServer by ListenTogether.customServerUrl.collectAsStateWithLifecycle()
    val serverState by ListenTogether.serverConnectionState.collectAsStateWithLifecycle()

    var nickname by remember { mutableStateOf(ListenTogether.nickname()) }
    var joinCode by remember { mutableStateOf("") }
    var serverInput by remember(customServer) { mutableStateOf(customServer) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val activeError = message ?: state.error

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Listen Together") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!ListenTogether.canJoin()) {
                    Text(
                        text = "Sign in to your account to create or join a party.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (activeError != null) {
                    Text(
                        text = activeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (state.inParty) {
                    val code = state.code.orEmpty()
                    val inviteUrl = ListenTogether.inviteLink(code)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Party code: $code",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${state.connection.name} · ${state.members.size}/${state.maxMembers} members" +
                                        if (state.clockSynced) " · ${state.roundTripMs}ms" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Party invite", inviteUrl))
                                Toast.makeText(context, "Invite link copied", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy invite link")
                            }
                        }
                    }

                    val isHost = state.you?.isHost == true
                    if (isHost) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Host-only control", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Only you can control playback and queue",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IosSwitch(
                                checked = state.hostOnlyControl,
                                onCheckedChange = { ListenTogether.setHostOnlyControl(it) },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Shared autoplay", style = MaterialTheme.typography.bodyMedium)
                            IosSwitch(
                                checked = state.playback.autoplayEnabled,
                                onCheckedChange = { ListenTogether.setAutoplay(it) },
                            )
                        }
                    } else if (state.controlsLocked) {
                        Text(
                            text = "The host has locked playback controls.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HorizontalDivider()
                    Text("Members", style = MaterialTheme.typography.labelLarge)
                    state.members.forEach { member ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val label = member.displayName.ifBlank { "Listener" } +
                                    (if (member.memberId == state.you?.memberId) " (you)" else "") +
                                    (if (member.isHost) " · Host" else "")
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (member.connected) "Connected" else "Reconnecting…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isHost && member.memberId != state.you?.memberId) {
                                IconButton(onClick = { ListenTogether.kick(member.memberId) }) {
                                    Icon(Icons.Rounded.PersonRemove, contentDescription = "Kick member")
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            busy = true
                            message = null
                            scope.launch {
                                ListenTogether.leaveParty()
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Leave party")
                    }
                } else {
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = {
                            nickname = it
                            ListenTogether.setNickname(it)
                        },
                        label = { Text("Nickname") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Button(
                        onClick = {
                            busy = true
                            message = null
                            scope.launch {
                                ListenTogether.createParty(nickname = nickname.trim())
                                    .onFailure { message = it.message ?: "Couldn't create party" }
                                busy = false
                            }
                        },
                        enabled = !busy && ListenTogether.canJoin(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (busy) "Working…" else "Create party")
                    }

                    HorizontalDivider()

                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { joinCode = it.uppercase().take(6) },
                        label = { Text("6-character party code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedButton(
                        onClick = {
                            busy = true
                            message = null
                            scope.launch {
                                ListenTogether.joinParty(joinCode.trim(), nickname = nickname.trim())
                                    .onFailure { message = it.message ?: "Couldn't join party" }
                                busy = false
                            }
                        },
                        enabled = !busy && ListenTogether.canJoin() && joinCode.length == 6,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Join party")
                    }
                }

                HorizontalDivider()
                Text("Server", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = "Active: ${ListenTogether.effectiveIdleServerBase().ifBlank { "None" }} (${serverState.health.name})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = serverInput,
                    onValueChange = { serverInput = it },
                    label = { Text("Custom server URL (optional)") },
                    placeholder = { Text(ListenTogether.defaultServer) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            val trimmed = serverInput.trim()
                            if (trimmed.isEmpty()) {
                                scope.launch {
                                    ListenTogether.setCustomServerUrl("")
                                    message = "Reset to default server"
                                }
                            } else {
                                when (val res = ListenTogether.parseAndNormalizeServerUrl(trimmed)) {
                                    is ServerUrlValidationResult.Valid -> scope.launch {
                                        ListenTogether.setCustomServerUrl(res.normalizedUrl)
                                        serverInput = res.normalizedUrl
                                        message = "Server updated"
                                    }
                                    is ServerUrlValidationResult.Invalid -> {
                                        message = "Invalid server URL (${res.error::class.simpleName ?: "invalid"})"
                                    }
                                }
                            }
                        },
                        enabled = !busy,
                    ) { Text("Apply server") }
                    if (customServer.isNotBlank()) {
                        TextButton(
                            onClick = {
                                serverInput = ""
                                scope.launch {
                                    ListenTogether.setCustomServerUrl("")
                                    message = "Reset to default server"
                                }
                            },
                            enabled = !busy,
                        ) { Text("Reset") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Done") }
        },
    )
}

@Composable
internal fun LanConnectSettingsDialog(onDismiss: () -> Unit) {
    val enabled by LanConnect.enabled.collectAsStateWithLifecycle()
    val currentName by LanConnect.name.collectAsStateWithLifecycle()
    val pairing by LanConnect.pairing.collectAsStateWithLifecycle()
    val paired by LanConnect.paired.collectAsStateWithLifecycle()
    val peers by LanConnect.peers.collectAsStateWithLifecycle()

    var nameInput by remember(currentName) { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("LAN Connect") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable LAN Connect", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (enabled) "${peers.size} online · ${paired.size} paired" else "Discoverable on local Wi-Fi when on",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IosSwitch(checked = enabled, onCheckedChange = { LanConnect.setEnabled(it) })
                }

                pairing?.let { req ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Pairing request: ${req.name}", fontWeight = FontWeight.SemiBold)
                            Text("Verification code: ${req.code}", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { LanConnect.acceptPairing() }) { Text("Accept") }
                                OutlinedButton(onClick = { LanConnect.declinePairing() }) { Text("Decline") }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Device name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = { LanConnect.rename(nameInput.trim().ifBlank { null }) },
                ) { Text("Save name") }

                if (paired.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Paired devices", style = MaterialTheme.typography.labelLarge)
                    paired.forEach { device ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(device.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    device.platform,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { LanConnect.forget(device.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Forget device")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
internal fun ProxySettingsDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val current = remember { AppSettings.proxyConfig }

    var enabled by remember { mutableStateOf(current.enabled) }
    var protocol by remember { mutableStateOf(current.protocol) }
    var host by remember { mutableStateOf(current.host) }
    var portText by remember { mutableStateOf(if (current.port > 0) current.port.toString() else "") }
    var username by remember { mutableStateOf(current.username) }
    var password by remember { mutableStateOf(current.password) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun draftConfig(): ProxyConfig = ProxyConfig(
        enabled = enabled,
        protocol = protocol,
        host = host,
        port = portText.trim().toIntOrNull() ?: 0,
        username = username,
        password = password,
    ).normalized()

    fun errorMessage(err: ProxyValidationError): String = when (err) {
        ProxyValidationError.HOST_REQUIRED -> "Host is required"
        ProxyValidationError.HOST_INVALID -> "Host is invalid"
        ProxyValidationError.PORT_REQUIRED -> "Port is required"
        ProxyValidationError.PORT_INVALID -> "Port must be between 1 and 65535"
    }

    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        title = { Text("Proxy") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Enable proxy", style = MaterialTheme.typography.bodyMedium)
                    IosSwitch(checked = enabled, onCheckedChange = { enabled = it })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProxyProtocol.entries.forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = { protocol = p },
                            label = { Text(p.name) },
                        )
                    }
                }

                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Host") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )

                status?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val candidate = draftConfig()
                            val validation = candidate.validationError(requireConfigured = true)
                            if (validation != null) {
                                status = errorMessage(validation)
                                return@OutlinedButton
                            }
                            testing = true
                            status = "Testing connection…"
                            scope.launch {
                                val res = ProxyTester.test(candidate.copy(enabled = true))
                                status = res.fold(
                                    onSuccess = { "Connection successful" },
                                    onFailure = { "Failed: ${it.message ?: "unreachable"}" },
                                )
                                testing = false
                            }
                        },
                        enabled = !testing,
                    ) { Text(if (testing) "Testing…" else "Test") }

                    TextButton(
                        onClick = {
                            AppSettings.clearProxy()
                            enabled = false
                            host = ""
                            portText = ""
                            username = ""
                            password = ""
                            status = "Proxy cleared"
                        },
                        enabled = !testing,
                    ) { Text("Clear") }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !testing) { Text("Cancel") }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val candidate = draftConfig()
                    val validation = candidate.validationError()
                    if (validation != null) {
                        status = errorMessage(validation)
                        return@TextButton
                    }
                    AppSettings.setProxyConfig(candidate)
                    onDismiss()
                },
                enabled = !testing,
            ) { Text("Save") }
        },
    )
}

@Composable
internal fun KaraokeMixerDialog(onDismiss: () -> Unit) {
    val featureEnabled by AppSettings.karaokeFeature.collectAsStateWithLifecycle()
    val karaokeEnabled by AppSettings.karaokeEnabled.collectAsStateWithLifecycle()
    val mix by AppSettings.karaokeMix.collectAsStateWithLifecycle()
    val status by AppSettings.karaokeStatus.collectAsStateWithLifecycle()
    val unsupported by KaraokeDevice.unsupported.collectAsStateWithLifecycle()

    val statusText = when (status) {
        KaraokeStatus.Off -> "Off"
        KaraokeStatus.Preparing -> "Preparing vocal separation…"
        KaraokeStatus.Singing -> "Active"
        KaraokeStatus.NotOnThisOutput -> "Unavailable on this output (bit-perfect or mono)"
        KaraokeStatus.Failed -> "Failed to run on this track or device"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Karaoke / Vocal Remover") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Karaoke feature", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when {
                                !KaraokeDevice.mayRun -> "Device does not meet memory/CPU requirements"
                                unsupported -> "Device benchmark was too slow for real-time separation"
                                else -> "Downloads the stem separation model when enabled"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IosSwitch(
                        checked = featureEnabled,
                        onCheckedChange = AppSettings::setKaraokeFeature,
                        enabled = KaraokeDevice.mayRun && !unsupported,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Active for current track", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IosSwitch(
                        checked = karaokeEnabled,
                        onCheckedChange = { AppSettings.karaokeEnabled.value = it },
                        enabled = featureEnabled && KaraokeDevice.mayRun && !unsupported,
                    )
                }

                HorizontalDivider()

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = mix.vocals <= 0.2f && mix.drums == 1f && mix.bass == 1f && mix.other == 1f,
                        onClick = {
                            AppSettings.setKaraokeLevel(KaraokeStem.Vocals, 0.1f)
                            AppSettings.setKaraokeLevel(KaraokeStem.Drums, 1f)
                            AppSettings.setKaraokeLevel(KaraokeStem.Bass, 1f)
                            AppSettings.setKaraokeLevel(KaraokeStem.Other, 1f)
                        },
                        label = { Text("Karaoke") },
                    )
                    FilterChip(
                        selected = mix.vocals == 1f && mix.drums == 1f && mix.bass == 1f && mix.other == 1f,
                        onClick = {
                            KaraokeStem.entries.forEach { AppSettings.setKaraokeLevel(it, 1f) }
                        },
                        label = { Text("Full") },
                    )
                    FilterChip(
                        selected = mix.vocals == 1f && mix.drums == 0f && mix.bass == 0f && mix.other == 0f,
                        onClick = {
                            AppSettings.setKaraokeLevel(KaraokeStem.Vocals, 1f)
                            AppSettings.setKaraokeLevel(KaraokeStem.Drums, 0f)
                            AppSettings.setKaraokeLevel(KaraokeStem.Bass, 0f)
                            AppSettings.setKaraokeLevel(KaraokeStem.Other, 0f)
                        },
                        label = { Text("Vocals") },
                    )
                }

                KaraokeStem.entries.forEach { stem ->
                    val level = mix[stem]
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(stem.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${(level * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Slider(
                            value = level,
                            onValueChange = { AppSettings.setKaraokeLevel(stem, it) },
                            valueRange = 0f..1f,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
internal fun ResonanceSettingsDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val currentEnabled by AppSettings.resonanceEnabled.collectAsStateWithLifecycle()
    val currentServer by AppSettings.resonanceServer.collectAsStateWithLifecycle()
    val currentUsername by AppSettings.resonanceUsername.collectAsStateWithLifecycle()
    val currentApiKey by AppSettings.resonanceApiKey.collectAsStateWithLifecycle()
    val currentPrimaryOnly by AppSettings.resonancePrimaryArtistOnly.collectAsStateWithLifecycle()
    val currentThreshold by AppSettings.resonanceThresholdPercent.collectAsStateWithLifecycle()

    var enabled by remember { mutableStateOf(currentEnabled) }
    var server by remember { mutableStateOf(currentServer) }
    var username by remember { mutableStateOf(currentUsername) }
    var apiKey by remember { mutableStateOf(currentApiKey) }
    var primaryOnly by remember { mutableStateOf(currentPrimaryOnly) }
    var threshold by remember { mutableStateOf(currentThreshold.toFloat()) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        title = { Text("Resonance Scrobbling") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Enable Resonance", style = MaterialTheme.typography.bodyMedium)
                    IosSwitch(checked = enabled, onCheckedChange = { enabled = it })
                }

                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = { Text("Server URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Primary artist only", style = MaterialTheme.typography.bodyMedium)
                    IosSwitch(checked = primaryOnly, onCheckedChange = { primaryOnly = it })
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Scrobble threshold", style = MaterialTheme.typography.bodyMedium)
                        Text("${threshold.roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                    Slider(
                        value = threshold,
                        onValueChange = { threshold = it },
                        valueRange = AppSettings.MIN_RESONANCE_THRESHOLD_PERCENT.toFloat()..
                            AppSettings.MAX_RESONANCE_THRESHOLD_PERCENT.toFloat(),
                    )
                }

                status?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            testing = true
                            status = "Checking credentials…"
                            scope.launch {
                                val ok = ResonanceManager.checkCredentials(
                                    server.trim().trimEnd('/'),
                                    username.trim(),
                                    apiKey.trim(),
                                )
                                status = if (ok) "Credentials valid" else "Check failed"
                                testing = false
                            }
                        },
                        enabled = !testing,
                    ) { Text(if (testing) "Checking…" else "Test") }

                    TextButton(
                        onClick = {
                            AppSettings.clearResonance()
                            enabled = false
                            server = ""
                            username = ""
                            apiKey = ""
                            status = "Cleared"
                        },
                        enabled = !testing,
                    ) { Text("Clear") }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !testing) { Text("Cancel") }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    AppSettings.setResonanceServer(server)
                    AppSettings.setResonanceUsername(username)
                    AppSettings.setResonanceApiKey(apiKey)
                    AppSettings.setResonancePrimaryArtistOnly(primaryOnly)
                    AppSettings.setResonanceThresholdPercent(threshold.roundToInt())
                    AppSettings.setResonanceEnabled(enabled)
                    onDismiss()
                },
                enabled = !testing,
            ) { Text("Save") }
        },
    )
}
