package com.music.comet.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import com.music.comet.ui.components.PillTextField
import com.music.comet.ui.player.KaraokeStatus
import com.music.comet.ui.player.KaraokeStem
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Centered accent action row inside a [SettingsGroup], matching [DestructiveRow]'s rhythm. */
@Composable
private fun AccentActionRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = ROW_INSET),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Labelled [PillTextField] laid out cleanly inside a [SettingsGroup] card. */
@Composable
private fun SettingsFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = label,
    enabled: Boolean = true,
    isPassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ROW_INSET, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
        )
        PillTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            enabled = enabled,
            isPassword = isPassword,
            container = MaterialTheme.colorScheme.background,
            keyboardOptions = keyboardOptions,
        )
    }
}

/** Subtle status line inside a [SettingsGroup] footer or card body. */
@Composable
private fun StatusMessageRow(
    message: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ROW_INSET, vertical = 10.dp),
    )
}

@Composable
private fun FullDivider() {
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
}

// ---------------------------------------------------------------------------
// Listen Together
// ---------------------------------------------------------------------------

@Composable
fun ListenTogetherSettingsScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle("Listen Together")

        if (activeError != null) {
            SettingsGroup(topSpacing = 0.dp) {
                StatusMessageRow(
                    message = activeError,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        if (state.inParty) {
            val code = state.code.orEmpty()
            val inviteUrl = ListenTogether.inviteLink(code)
            val isHost = state.you?.isHost == true

            SettingsGroup(
                header = "Current party",
                footer = "Share the code or invite link so friends listen in sync with your queue.",
                topSpacing = if (activeError == null) 0.dp else 16.dp,
            ) {
                SettingsRow(
                    icon = Icons.Rounded.Groups,
                    title = "Party code",
                    subtitle = "${state.connection.name} · ${state.members.size}/${state.maxMembers} members" +
                        if (state.clockSynced) " · ${state.roundTripMs}ms" else "",
                    value = code,
                    trailing = {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy invite link",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Party invite", inviteUrl))
                        Toast.makeText(context, "Invite link copied", Toast.LENGTH_SHORT).show()
                    },
                )
                if (isHost) {
                    RowDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Tune,
                        title = "Host-only control",
                        subtitle = "Only you can control playback and the queue",
                        trailing = {
                            IosSwitch(
                                checked = state.hostOnlyControl,
                                onCheckedChange = { ListenTogether.setHostOnlyControl(it) },
                            )
                        },
                        onClick = { ListenTogether.setHostOnlyControl(!state.hostOnlyControl) },
                    )
                    RowDivider()
                    SettingsRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Shared autoplay",
                        subtitle = "Keep adding matching tracks for everyone",
                        trailing = {
                            IosSwitch(
                                checked = state.playback.autoplayEnabled,
                                onCheckedChange = { ListenTogether.setAutoplay(it) },
                            )
                        },
                        onClick = { ListenTogether.setAutoplay(!state.playback.autoplayEnabled) },
                    )
                } else if (state.controlsLocked) {
                    RowDivider()
                    StatusMessageRow("The host has locked playback controls.")
                }
                FullDivider()
                DestructiveRow(
                    label = if (busy) "Leaving…" else "Leave party",
                    enabled = !busy,
                    onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            ListenTogether.leaveParty()
                            busy = false
                        }
                    },
                )
            }

            SettingsGroup(header = "Members (${state.members.size}/${state.maxMembers})") {
                state.members.forEachIndexed { index, member ->
                    if (index > 0) RowDivider()
                    val name = member.displayName.ifBlank { "Listener" } +
                        (if (member.memberId == state.you?.memberId) " (you)" else "")
                    SettingsRow(
                        icon = Icons.Rounded.Person,
                        title = name,
                        subtitle = if (member.connected) "Connected" else "Reconnecting…",
                        value = if (member.isHost) "Host" else null,
                        trailing = if (isHost && member.memberId != state.you?.memberId) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.PersonRemove,
                                    contentDescription = "Kick member",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable { ListenTogether.kick(member.memberId) },
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        } else {
            SettingsGroup(
                header = "Start a party",
                footer = if (!ListenTogether.canJoin()) {
                    "Sign in to your Google account under Account & Scrobbling to create or join a party."
                } else {
                    "Your personal queue is safely saved and restored when you leave."
                },
                topSpacing = if (activeError == null) 0.dp else 16.dp,
            ) {
                SettingsFieldRow(
                    label = "Nickname",
                    value = nickname,
                    onValueChange = {
                        nickname = it
                        ListenTogether.setNickname(it)
                    },
                    placeholder = "Display name",
                )
                FullDivider()
                AccentActionRow(
                    label = if (busy) "Working…" else "Create party",
                    enabled = !busy && ListenTogether.canJoin(),
                    onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            ListenTogether.createParty(nickname = nickname.trim())
                                .onFailure { message = it.message ?: "Couldn't create party" }
                            busy = false
                        }
                    },
                )
            }

            SettingsGroup(header = "Join with code") {
                SettingsFieldRow(
                    label = "6-character party code",
                    value = joinCode,
                    onValueChange = { joinCode = it.uppercase().take(6) },
                    placeholder = "ABC123",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
                FullDivider()
                AccentActionRow(
                    label = "Join party",
                    enabled = !busy && ListenTogether.canJoin() && joinCode.length == 6,
                    onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            ListenTogether.joinParty(joinCode.trim(), nickname = nickname.trim())
                                .onFailure { message = it.message ?: "Couldn't join party" }
                            busy = false
                        }
                    },
                )
            }
        }

        SettingsGroup(
            header = "Party server",
            footer = "Active: ${ListenTogether.effectiveIdleServerBase().ifBlank { "None" }} (${serverState.health.name})",
        ) {
            SettingsFieldRow(
                label = "Custom server URL (optional)",
                value = serverInput,
                onValueChange = { serverInput = it },
                placeholder = ListenTogether.defaultServer,
            )
            FullDivider()
            AccentActionRow(
                label = "Apply server",
                enabled = !busy,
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
            )
            if (customServer.isNotBlank()) {
                FullDivider()
                DestructiveRow(
                    label = "Reset to default server",
                    enabled = !busy,
                    onClick = {
                        serverInput = ""
                        scope.launch {
                            ListenTogether.setCustomServerUrl("")
                            message = "Reset to default server"
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------------------
// LAN Connect
// ---------------------------------------------------------------------------

@Composable
fun LanConnectSettingsScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val enabled by LanConnect.enabled.collectAsStateWithLifecycle()
    val currentName by LanConnect.name.collectAsStateWithLifecycle()
    val pairing by LanConnect.pairing.collectAsStateWithLifecycle()
    val paired by LanConnect.paired.collectAsStateWithLifecycle()
    val peers by LanConnect.peers.collectAsStateWithLifecycle()

    var nameInput by remember(currentName) { mutableStateOf(currentName) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle("LAN Connect")

        pairing?.let { req ->
            SettingsGroup(
                header = "Pairing request",
                footer = "Confirm that the verification code matches on both devices before accepting.",
                topSpacing = 0.dp,
            ) {
                SettingsRow(
                    icon = Icons.Rounded.Devices,
                    title = req.name,
                    subtitle = req.platform,
                    value = req.code,
                )
                FullDivider()
                AccentActionRow(
                    label = "Accept pairing",
                    onClick = { LanConnect.acceptPairing() },
                )
                FullDivider()
                DestructiveRow(
                    label = "Decline",
                    onClick = { LanConnect.declinePairing() },
                )
            }
        }

        SettingsGroup(
            header = "Discovery",
            footer = "Makes this phone discoverable on your local Wi-Fi network for pairing.",
            topSpacing = if (pairing == null) 0.dp else 16.dp,
        ) {
            SettingsRow(
                icon = Icons.Rounded.Wifi,
                title = "Enable LAN Connect",
                subtitle = if (enabled) "${peers.size} online · ${paired.size} paired" else "Off",
                trailing = {
                    IosSwitch(
                        checked = enabled,
                        onCheckedChange = { LanConnect.setEnabled(it) },
                    )
                },
                onClick = { LanConnect.setEnabled(!enabled) },
            )
            RowDivider()
            SettingsFieldRow(
                label = "Device name",
                value = nameInput,
                onValueChange = { nameInput = it },
                placeholder = "Comet",
            )
            FullDivider()
            AccentActionRow(
                label = "Save device name",
                onClick = { LanConnect.rename(nameInput.trim().ifBlank { null }) },
            )
        }

        if (paired.isNotEmpty()) {
            SettingsGroup(header = "Paired devices") {
                paired.forEachIndexed { index, device ->
                    if (index > 0) RowDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Devices,
                        title = device.name,
                        subtitle = device.platform,
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Forget device",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable { LanConnect.forget(device.id) },
                            )
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------------------
// Proxy
// ---------------------------------------------------------------------------

@Composable
fun ProxySettingsScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val current = remember { AppSettings.proxyConfig }

    var enabled by remember { mutableStateOf(current.enabled) }
    var protocol by remember { mutableStateOf(current.protocol) }
    var host by remember { mutableStateOf(current.host) }
    var portText by remember { mutableStateOf(if (current.port > 0) current.port.toString() else "") }
    var username by remember { mutableStateOf(current.username) }
    var password by remember { mutableStateOf(current.password) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle("Proxy")

        SettingsGroup(
            footer = "Routes HTTP and HTTPS traffic through this proxy. Invalid enabled settings fail closed instead of bypassing the proxy.",
            topSpacing = 0.dp,
        ) {
            SettingsRow(
                icon = Icons.Rounded.Public,
                title = "Enable proxy",
                subtitle = if (enabled && host.isNotBlank() && portText.isNotBlank()) {
                    "${protocol.name} ${host.trim()}:$portText"
                } else {
                    "Off"
                },
                trailing = {
                    IosSwitch(checked = enabled, onCheckedChange = { enabled = it })
                },
                onClick = { enabled = !enabled },
            )
            RowDivider()
            Column(modifier = Modifier.padding(top = 10.dp, bottom = 14.dp)) {
                Text(
                    text = "Protocol",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = ROW_INSET, bottom = 8.dp),
                )
                SegmentedControl(
                    options = ProxyProtocol.entries.map { it.name },
                    selectedIndex = ProxyProtocol.entries.indexOf(protocol),
                    onSelect = { protocol = ProxyProtocol.entries[it] },
                    modifier = Modifier.padding(horizontal = ROW_INSET),
                )
            }
        }

        SettingsGroup(header = "Endpoint") {
            SettingsFieldRow(
                label = "Host",
                value = host,
                onValueChange = { host = it },
                placeholder = "127.0.0.1 or proxy.example.com",
            )
            RowDivider()
            SettingsFieldRow(
                label = "Port",
                value = portText,
                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                placeholder = "8080",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }

        SettingsGroup(
            header = "Authentication",
            footer = "Password is stored in encrypted device storage.",
        ) {
            SettingsFieldRow(
                label = "Username (optional)",
                value = username,
                onValueChange = { username = it },
                placeholder = "Optional",
            )
            RowDivider()
            SettingsFieldRow(
                label = "Password (optional)",
                value = password,
                onValueChange = { password = it },
                placeholder = "Optional",
                isPassword = true,
            )
        }

        SettingsGroup {
            status?.let { msg ->
                StatusMessageRow(
                    message = msg,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FullDivider()
            }
            AccentActionRow(
                label = "Save proxy",
                enabled = !testing,
                onClick = {
                    val candidate = draftConfig()
                    val validation = candidate.validationError()
                    if (validation != null) {
                        statusIsError = true
                        status = errorMessage(validation)
                        return@AccentActionRow
                    }
                    AppSettings.setProxyConfig(candidate)
                    statusIsError = false
                    status = "Proxy saved"
                },
            )
            FullDivider()
            AccentActionRow(
                label = if (testing) "Testing connection…" else "Test connection",
                enabled = !testing,
                onClick = {
                    val candidate = draftConfig()
                    val validation = candidate.validationError(requireConfigured = true)
                    if (validation != null) {
                        statusIsError = true
                        status = errorMessage(validation)
                        return@AccentActionRow
                    }
                    testing = true
                    statusIsError = false
                    status = "Testing connection…"
                    scope.launch {
                        val res = ProxyTester.test(candidate.copy(enabled = true))
                        res.fold(
                            onSuccess = {
                                statusIsError = false
                                status = "Connection successful"
                            },
                            onFailure = {
                                statusIsError = true
                                status = "Failed: ${it.message ?: "unreachable"}"
                            },
                        )
                        testing = false
                    }
                },
            )
            FullDivider()
            DestructiveRow(
                label = "Clear proxy",
                enabled = !testing,
                onClick = {
                    AppSettings.clearProxy()
                    enabled = false
                    host = ""
                    portText = ""
                    username = ""
                    password = ""
                    statusIsError = false
                    status = "Proxy cleared"
                },
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------------------
// Karaoke / Vocal Remover
// ---------------------------------------------------------------------------

@Composable
fun KaraokeSettingsScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val featureEnabled by AppSettings.karaokeFeature.collectAsStateWithLifecycle()
    val karaokeEnabled by AppSettings.karaokeEnabled.collectAsStateWithLifecycle()
    val mix by AppSettings.karaokeMix.collectAsStateWithLifecycle()
    val status by AppSettings.karaokeStatus.collectAsStateWithLifecycle()
    val unsupported by KaraokeDevice.unsupported.collectAsStateWithLifecycle()
    val supported = KaraokeDevice.mayRun && !unsupported

    val statusText = when (status) {
        KaraokeStatus.Off -> "Off"
        KaraokeStatus.Preparing -> "Preparing vocal separation…"
        KaraokeStatus.Singing -> "Active"
        KaraokeStatus.NotOnThisOutput -> "Unavailable on this output (bit-perfect or mono)"
        KaraokeStatus.Failed -> "Failed to run on this track or device"
    }

    val presetIndex = when {
        mix.vocals <= 0.2f && mix.drums == 1f && mix.bass == 1f && mix.other == 1f -> 0
        mix.vocals == 1f && mix.drums == 1f && mix.bass == 1f && mix.other == 1f -> 1
        mix.vocals == 1f && mix.drums == 0f && mix.bass == 0f && mix.other == 0f -> 2
        else -> -1
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle("Karaoke")

        SettingsGroup(
            footer = when {
                !KaraokeDevice.mayRun -> "This device does not meet the memory/CPU requirements for real-time stem separation."
                unsupported -> "The benchmark was too slow for real-time separation on this device."
                else -> "Downloads the on-device stem separation model when enabled."
            },
            topSpacing = 0.dp,
        ) {
            SettingsRow(
                icon = Icons.Rounded.Mic,
                title = "Enable Karaoke feature",
                subtitle = if (supported) "4-stem on-device separation" else "Not supported on this device",
                enabled = supported,
                trailing = {
                    IosSwitch(
                        checked = featureEnabled,
                        onCheckedChange = AppSettings::setKaraokeFeature,
                        enabled = supported,
                    )
                },
                onClick = { if (supported) AppSettings.setKaraokeFeature(!featureEnabled) },
            )
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.AutoAwesome,
                title = "Active for current track",
                subtitle = statusText,
                enabled = featureEnabled && supported,
                trailing = {
                    IosSwitch(
                        checked = karaokeEnabled,
                        onCheckedChange = { AppSettings.karaokeEnabled.value = it },
                        enabled = featureEnabled && supported,
                    )
                },
                onClick = {
                    if (featureEnabled && supported) {
                        AppSettings.karaokeEnabled.value = !karaokeEnabled
                    }
                },
            )
        }

        SettingsGroup(header = "Preset") {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                SegmentedControl(
                    options = listOf("Karaoke", "Full mix", "Vocals"),
                    selectedIndex = presetIndex,
                    onSelect = { idx ->
                        when (idx) {
                            0 -> {
                                AppSettings.setKaraokeLevel(KaraokeStem.Vocals, 0.1f)
                                AppSettings.setKaraokeLevel(KaraokeStem.Drums, 1f)
                                AppSettings.setKaraokeLevel(KaraokeStem.Bass, 1f)
                                AppSettings.setKaraokeLevel(KaraokeStem.Other, 1f)
                            }
                            1 -> KaraokeStem.entries.forEach { AppSettings.setKaraokeLevel(it, 1f) }
                            2 -> {
                                AppSettings.setKaraokeLevel(KaraokeStem.Vocals, 1f)
                                AppSettings.setKaraokeLevel(KaraokeStem.Drums, 0f)
                                AppSettings.setKaraokeLevel(KaraokeStem.Bass, 0f)
                                AppSettings.setKaraokeLevel(KaraokeStem.Other, 0f)
                            }
                        }
                    },
                    modifier = Modifier.padding(horizontal = ROW_INSET),
                )
            }
        }

        SettingsGroup(header = "Stem levels") {
            KaraokeStem.entries.forEachIndexed { index, stem ->
                if (index > 0) RowDivider()
                val level = mix[stem]
                SliderRow(
                    icon = Icons.Rounded.Tune,
                    title = stem.name,
                    value = "${(level * 100f).roundToInt()}%",
                    sliderValue = level,
                    onSliderValue = { AppSettings.setKaraokeLevel(stem, it) },
                    valueRange = 0f..1f,
                    steps = 0,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------------------
// Resonance Scrobbling
// ---------------------------------------------------------------------------

@Composable
fun ResonanceSettingsScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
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
    var statusIsError by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle("Resonance")

        SettingsGroup(
            footer = "Scrobble plays to a self-hosted Resonance server. Your API key is stored securely.",
            topSpacing = 0.dp,
        ) {
            SettingsRow(
                icon = Icons.Rounded.Sync,
                title = "Enable Resonance",
                subtitle = if (enabled && username.isNotBlank()) "Enabled ($username)" else if (enabled) "Enabled" else "Off",
                trailing = {
                    IosSwitch(checked = enabled, onCheckedChange = { enabled = it })
                },
                onClick = { enabled = !enabled },
            )
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.Person,
                title = "Primary artist only",
                subtitle = "Submit only the lead credited artist on collaborations",
                trailing = {
                    IosSwitch(checked = primaryOnly, onCheckedChange = { primaryOnly = it })
                },
                onClick = { primaryOnly = !primaryOnly },
            )
        }

        SettingsGroup(header = "Server credentials") {
            SettingsFieldRow(
                label = "Server URL",
                value = server,
                onValueChange = { server = it },
                placeholder = "https://resonance.example.com",
            )
            RowDivider()
            SettingsFieldRow(
                label = "Username",
                value = username,
                onValueChange = { username = it },
                placeholder = "Username",
            )
            RowDivider()
            SettingsFieldRow(
                label = "API key",
                value = apiKey,
                onValueChange = { apiKey = it },
                placeholder = "API key",
                isPassword = true,
            )
        }

        SettingsGroup(header = "Scrobble timing") {
            SliderRow(
                icon = Icons.Rounded.Tune,
                title = "Scrobble threshold",
                subtitle = "Percent of a track played before submitting",
                value = "${threshold.roundToInt()}%",
                sliderValue = threshold,
                onSliderValue = { threshold = it },
                valueRange = AppSettings.MIN_RESONANCE_THRESHOLD_PERCENT.toFloat()..
                    AppSettings.MAX_RESONANCE_THRESHOLD_PERCENT.toFloat(),
                steps = 17,
            )
        }

        SettingsGroup {
            status?.let { msg ->
                StatusMessageRow(
                    message = msg,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FullDivider()
            }
            AccentActionRow(
                label = "Save settings",
                enabled = !testing,
                onClick = {
                    AppSettings.setResonanceServer(server)
                    AppSettings.setResonanceUsername(username)
                    AppSettings.setResonanceApiKey(apiKey)
                    AppSettings.setResonancePrimaryArtistOnly(primaryOnly)
                    AppSettings.setResonanceThresholdPercent(threshold.roundToInt())
                    AppSettings.setResonanceEnabled(enabled)
                    statusIsError = false
                    status = "Saved"
                },
            )
            FullDivider()
            AccentActionRow(
                label = if (testing) "Checking credentials…" else "Test credentials",
                enabled = !testing,
                onClick = {
                    testing = true
                    statusIsError = false
                    status = "Checking credentials…"
                    scope.launch {
                        val ok = ResonanceManager.checkCredentials(
                            server.trim().trimEnd('/'),
                            username.trim(),
                            apiKey.trim(),
                        )
                        statusIsError = !ok
                        status = if (ok) "Credentials valid" else "Check failed"
                        testing = false
                    }
                },
            )
            FullDivider()
            DestructiveRow(
                label = "Clear credentials",
                enabled = !testing,
                onClick = {
                    AppSettings.clearResonance()
                    enabled = false
                    server = ""
                    username = ""
                    apiKey = ""
                    statusIsError = false
                    status = "Cleared"
                },
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}
