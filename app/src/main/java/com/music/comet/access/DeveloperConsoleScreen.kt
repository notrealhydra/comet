package com.music.comet.access

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.comet.R

private enum class UserFilter { ALL, PENDING, ACTIVE, EXPIRING, EXPIRED, REVOKED }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeveloperConsoleScreen(
    uiState: AccessGateUiState,
    currentUid: String,
    onClose: () -> Unit,
    onPreviewPaywall: () -> Unit,
    onGrantAccess: (String, Long?, String) -> Unit,
    onRevokeAccess: (String) -> Unit,
    onSaveDeveloperNote: (String, String) -> Unit,
    onCreateInvite: (String, Long?, String, String) -> Unit,
    onDeleteInvite: (String) -> Unit,
    onPromoteAdmin: (UserAccess) -> Unit,
    onRemoveAdmin: (String) -> Unit,
    onSaveSettings: (Boolean, String, String, String, String) -> Unit,
    onClearFeedback: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.actionFeedback) {
        val msg = uiState.actionFeedback ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onClearFeedback()
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(UserFilter.ALL) }

    var grantTarget by remember { mutableStateOf<UserAccess?>(null) }
    var noteTarget by remember { mutableStateOf<UserAccess?>(null) }
    var showInviteDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.dev_console_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = stringResource(R.string.dev_console_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("dev_console_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = onPreviewPaywall,
                        modifier = Modifier.testTag("dev_preview_paywall_button"),
                    ) {
                        Icon(Icons.Rounded.Visibility, contentDescription = stringResource(R.string.dev_preview_paywall))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.dev_tab_users)) },
                    modifier = Modifier.testTag("dev_tab_users"),
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.dev_tab_invites)) },
                    modifier = Modifier.testTag("dev_tab_invites"),
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text(stringResource(R.string.dev_tab_team)) },
                    modifier = Modifier.testTag("dev_tab_team"),
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text(stringResource(R.string.dev_tab_settings)) },
                    modifier = Modifier.testTag("dev_tab_settings"),
                )
            }

            when (selectedTab) {
                0 -> UsersTab(
                    users = uiState.allUsers,
                    nowMs = uiState.nowMs,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    filter = filter,
                    onFilterChange = { filter = it },
                    onApprove = { grantTarget = it },
                    onRevoke = { onRevokeAccess(it.userId) },
                    onEditNote = { noteTarget = it },
                    onPromote = onPromoteAdmin,
                )
                1 -> InvitesTab(
                    invites = uiState.allInvites,
                    onOpenNewInvite = { showInviteDialog = true },
                    onDeleteInvite = onDeleteInvite,
                )
                2 -> TeamTab(
                    admins = uiState.allAdmins,
                    currentUid = currentUid,
                    onRemoveAdmin = onRemoveAdmin,
                )
                3 -> SettingsTab(
                    config = uiState.paywallConfig,
                    onSave = onSaveSettings,
                )
            }
        }
    }

    grantTarget?.let { target ->
        GrantDurationDialog(
            user = target,
            onDismiss = { grantTarget = null },
            onSelect = { preset ->
                onGrantAccess(target.userId, preset.durationSeconds, preset.label)
                grantTarget = null
            },
        )
    }

    noteTarget?.let { target ->
        EditNoteDialog(
            initial = target.developerNote.orEmpty(),
            onDismiss = { noteTarget = null },
            onSave = { note ->
                onSaveDeveloperNote(target.userId, note)
                noteTarget = null
            },
        )
    }

    if (showInviteDialog) {
        CreateInviteDialog(
            onDismiss = { showInviteDialog = false },
            onCreate = { email, preset, note ->
                onCreateInvite(email, preset.durationSeconds, preset.label, note)
                showInviteDialog = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsersTab(
    users: List<UserAccess>,
    nowMs: Long,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    filter: UserFilter,
    onFilterChange: (UserFilter) -> Unit,
    onApprove: (UserAccess) -> Unit,
    onRevoke: (UserAccess) -> Unit,
    onEditNote: (UserAccess) -> Unit,
    onPromote: (UserAccess) -> Unit,
) {
    val filtered = remember(users, searchQuery, filter, nowMs) {
        val q = searchQuery.trim().lowercase()
        users.filter { u ->
            val matchesQuery = q.isEmpty() ||
                u.email.lowercase().contains(q) ||
                u.displayName.lowercase().contains(q)
            val matchesFilter = when (filter) {
                UserFilter.ALL -> true
                UserFilter.PENDING -> u.status == AccessStatus.PENDING
                UserFilter.ACTIVE -> u.isActiveApproved(nowMs)
                UserFilter.EXPIRING -> u.isExpiringSoon(nowMs)
                UserFilter.EXPIRED -> u.status == AccessStatus.APPROVED && u.isExpired(nowMs)
                UserFilter.REVOKED -> u.status == AccessStatus.REVOKED
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text(stringResource(R.string.dev_search_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dev_user_search_input"),
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    UserFilter.ALL to R.string.dev_filter_all,
                    UserFilter.PENDING to R.string.dev_filter_pending,
                    UserFilter.ACTIVE to R.string.dev_filter_active,
                    UserFilter.EXPIRING to R.string.dev_filter_expiring,
                    UserFilter.EXPIRED to R.string.dev_filter_expired,
                    UserFilter.REVOKED to R.string.dev_filter_revoked,
                ).forEach { (f, labelRes) ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { onFilterChange(f) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.dev_no_users),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        } else {
            items(filtered, key = { it.userId }) { user ->
                UserAccessCard(
                    user = user,
                    nowMs = nowMs,
                    onApprove = { onApprove(user) },
                    onRevoke = { onRevoke(user) },
                    onEditNote = { onEditNote(user) },
                    onPromote = { onPromote(user) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserAccessCard(
    user: UserAccess,
    nowMs: Long,
    onApprove: () -> Unit,
    onRevoke: () -> Unit,
    onEditNote: () -> Unit,
    onPromote: () -> Unit,
) {
    val badge = when {
        user.status == AccessStatus.REVOKED -> "Revoked"
        user.status == AccessStatus.PENDING -> "Pending"
        user.isExpired(nowMs) -> "Expired"
        user.accessExpiresAt == null -> user.durationLabel ?: "Lifetime"
        else -> formatRemainingDuration(user.accessExpiresAt, nowMs)?.let { "$it left" } ?: "Active"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.displayName.ifBlank { user.email },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = user.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (!user.boundDeviceName.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.dev_active_device_label, user.boundDeviceName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!user.paymentNote.isNullOrBlank()) {
                Text(
                    text = "Request: ${user.paymentNote}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!user.developerNote.isNullOrBlank()) {
                Text(
                    text = "Note: ${user.developerNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onApprove,
                    modifier = Modifier.testTag("dev_approve_${user.userId}"),
                ) {
                    Text(stringResource(R.string.dev_approve_button))
                }
                OutlinedButton(
                    onClick = onRevoke,
                    modifier = Modifier.testTag("dev_revoke_${user.userId}"),
                ) {
                    Text(stringResource(R.string.dev_revoke_button))
                }
                TextButton(onClick = onEditNote) {
                    Text(stringResource(R.string.dev_note_button))
                }
                TextButton(onClick = onPromote) {
                    Text("Make Dev")
                }
            }
        }
    }
}

@Composable
private fun InvitesTab(
    invites: List<PreApprovedInvite>,
    onOpenNewInvite: () -> Unit,
    onDeleteInvite: (String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Button(
                onClick = onOpenNewInvite,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dev_new_invite_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.dev_invite_button))
            }
        }
        if (invites.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.dev_no_invites),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        } else {
            items(invites, key = { it.email }) { invite ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(invite.email, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${invite.durationLabel} · ${if (invite.isConsumed) "Redeemed" else "Pending"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDeleteInvite(invite.email) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamTab(
    admins: List<AdminRole>,
    currentUid: String,
    onRemoveAdmin: (String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Primary Developer", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(PRIMARY_DEVELOPER_EMAIL, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        items(admins, key = { it.id }) { admin ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(admin.displayName ?: admin.email, style = MaterialTheme.typography.titleSmall)
                        Text(admin.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (admin.id != currentUid) {
                        IconButton(onClick = { onRemoveAdmin(admin.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    config: PaywallConfig,
    onSave: (Boolean, String, String, String, String) -> Unit,
) {
    var enabled by rememberSaveable(config.paywallEnabled) { mutableStateOf(config.paywallEnabled) }
    var priceLabel by rememberSaveable(config.priceLabel) { mutableStateOf(config.priceLabel) }
    var headline by rememberSaveable(config.headline) { mutableStateOf(config.headline) }
    var instructions by rememberSaveable(config.instructions) { mutableStateOf(config.instructions) }
    var contactInfo by rememberSaveable(config.contactInfo) { mutableStateOf(config.contactInfo) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.dev_paywall_toggle_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.dev_paywall_toggle_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { enabled = it },
                modifier = Modifier.testTag("dev_paywall_enabled_switch"),
            )
        }

        OutlinedTextField(
            value = priceLabel,
            onValueChange = { if (it.length <= 60) priceLabel = it },
            label = { Text(stringResource(R.string.dev_price_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = headline,
            onValueChange = { if (it.length <= 120) headline = it },
            label = { Text(stringResource(R.string.dev_headline_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = instructions,
            onValueChange = { if (it.length <= 600) instructions = it },
            label = { Text(stringResource(R.string.dev_instructions_label)) },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = contactInfo,
            onValueChange = { if (it.length <= 200) contactInfo = it },
            label = { Text(stringResource(R.string.dev_contact_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { onSave(enabled, priceLabel, headline, instructions, contactInfo) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("dev_save_settings_button"),
        ) {
            Text(stringResource(R.string.dev_save_settings))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GrantDurationDialog(
    user: UserAccess,
    onDismiss: () -> Unit,
    onSelect: (AccessDurationPreset) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Grant Access") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Select duration for ${user.email}:")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AccessDurationPreset.entries.forEach { preset ->
                        OutlinedButton(onClick = { onSelect(preset) }) {
                            Text(preset.label)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun EditNoteDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var note by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.access_developer_message_label)) },
        text = {
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 300) note = it },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(note) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateInviteDialog(
    onDismiss: () -> Unit,
    onCreate: (String, AccessDurationPreset, String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var preset by rememberSaveable { mutableStateOf(AccessDurationPreset.THIRTY_DAYS) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dev_invite_button)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(stringResource(R.string.access_email_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AccessDurationPreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = { Text(p.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 300) note = it },
                    label = { Text(stringResource(R.string.dev_note_button)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(email, preset, note) },
                enabled = email.trim().contains("@"),
            ) {
                Text(stringResource(R.string.dev_invite_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
