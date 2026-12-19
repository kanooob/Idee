package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.SyncFrequency
import com.example.nostr.NostrCrypto
import com.example.nostr.NostrSyncClient
import com.example.nostr.PasswordLoadOutcome
import com.example.nostr.PasswordManagerHelper
import com.example.nostr.PasswordSaveOutcome
import com.example.ui.NotesViewModel
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CloudSettingsScreen(
    viewModel: NotesViewModel,
    onBackClick: () -> Unit,
) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val nostrStatus by viewModel.nostrStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val currentPrefs = prefs
    var customRelayInput by remember(currentPrefs?.nostrCustomRelay) {
        mutableStateOf(currentPrefs?.nostrCustomRelay ?: "")
    }
    var customRelayError by remember { mutableStateOf<String?>(null) }
    var showSecretKey by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importKeyInput by remember { mutableStateOf("") }
    var importKeyError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(nostrStatus.lastMessage) {
        val msg = nostrStatus.lastMessage
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.clearNostrStatusMessage()
        }
    }

    val privBytes = remember(currentPrefs?.nostrPrivKeyHex) {
        currentPrefs?.nostrPrivKeyHex?.let { NostrCrypto.fromHexOrNull(it) }
    }
    val nsec = remember(privBytes) {
        privBytes?.let { NostrCrypto.encodeNsec(it) }
    }
    val activeRelays = remember(currentPrefs?.nostrCustomRelay) {
        NostrSyncClient.buildRelayList(currentPrefs?.nostrCustomRelay.orEmpty())
    }
    val lastSyncLabel = remember(currentPrefs?.lastNostrSyncAt) {
        val ts = currentPrefs?.lastNostrSyncAt ?: 0L
        if (ts > 0L) {
            SimpleDateFormat("dd/MM/yyyy 'à' HH:mm", Locale.FRANCE).format(Date(ts))
        } else {
            null
        }
    }
    val isNostrEnabled = currentPrefs?.nostrEnabled == true

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("cloud_settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.settings_nostr_section),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = if (isNostrEnabled) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isNostrEnabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SettingsIconBadge(
                                    icon = if (isNostrEnabled) Icons.Outlined.Cloud else Icons.Outlined.CloudOff,
                                    containerColor = if (isNostrEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    tint = if (isNostrEnabled) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_nostr_toggle),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = if (isNostrEnabled) {
                                            if (lastSyncLabel != null) {
                                                stringResource(R.string.settings_nostr_last_sync, lastSyncLabel)
                                            } else {
                                                stringResource(R.string.settings_nostr_never_synced)
                                            }
                                        } else {
                                            stringResource(R.string.settings_nostr_toggle_desc)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = isNostrEnabled,
                                    onCheckedChange = { enabled ->
                                        scope.launch {
                                            val generatedOrExistingNsec = viewModel.toggleNostrCloud(enabled)
                                            if (enabled && generatedOrExistingNsec != null && currentPrefs?.nostrPrivKeyHex.isNullOrBlank()) {
                                                val pseudo = currentPrefs?.pseudo?.trim().orEmpty().ifBlank { "Mes Idée" }
                                                PasswordManagerHelper.saveNostrKey(
                                                    context = context,
                                                    pseudo = pseudo,
                                                    nsecKey = generatedOrExistingNsec,
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("settings_nostr_switch"),
                                )
                            }

                            AnimatedVisibility(visible = isNostrEnabled && nsec != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        enabled = !nostrStatus.isSyncing,
                                        onClick = { viewModel.syncToNostrNow(silent = false) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_nostr_sync_button"),
                                    ) {
                                        if (nostrStatus.isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.CloudUpload,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.settings_nostr_sync_now))
                                        }
                                    }
                                    OutlinedButton(
                                        enabled = !nostrStatus.isSyncing,
                                        onClick = { viewModel.restoreFromNostrNow() },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_nostr_restore_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CloudDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.settings_nostr_restore_now))
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = isNostrEnabled && nsec != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            SettingsGroup(title = stringResource(R.string.settings_sync_frequency_title)) {
                                val selectedFreq = currentPrefs?.syncFrequency ?: SyncFrequency.ON_NOTE_SAVE
                                val options = listOf(
                                    Triple(
                                        SyncFrequency.ON_NOTE_SAVE,
                                        R.string.settings_freq_on_save,
                                        R.string.settings_freq_on_save_desc,
                                    ),
                                    Triple(
                                        SyncFrequency.HOURLY,
                                        R.string.settings_freq_hourly,
                                        R.string.settings_freq_hourly_desc,
                                    ),
                                    Triple(
                                        SyncFrequency.EVERY_6_HOURS,
                                        R.string.settings_freq_6h,
                                        R.string.settings_freq_6h_desc,
                                    ),
                                    Triple(
                                        SyncFrequency.DAILY,
                                        R.string.settings_freq_daily,
                                        R.string.settings_freq_daily_desc,
                                    ),
                                )
                                options.forEachIndexed { index, (freq, labelRes, descRes) ->
                                    val isSelected = selectedFreq == freq
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { viewModel.updateSyncFrequency(freq) }
                                            .heightIn(min = 58.dp)
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("settings_freq_${freq.storageKey}"),
                                    ) {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = { viewModel.updateSyncFrequency(freq) },
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(labelRes),
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(descRes),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (index < options.lastIndex) {
                                        SettingsDivider()
                                    }
                                }
                            }

                            if (nsec != null) {
                                SettingsGroup(title = stringResource(R.string.settings_nostr_privkey_label)) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.background,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = if (showSecretKey) nsec else "nsec1••••••••••••••••••••••••••",
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontFamily = JetBrainsMonoFamily,
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                IconButton(onClick = { showSecretKey = !showSecretKey }) {
                                                    Icon(
                                                        imageVector = if (showSecretKey) {
                                                            Icons.Outlined.VisibilityOff
                                                        } else {
                                                            Icons.Outlined.Visibility
                                                        },
                                                        contentDescription = "Afficher ou masquer la clé",
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        clipboard.setText(AnnotatedString(nsec))
                                                        Toast.makeText(context, "nsec copié", Toast.LENGTH_SHORT).show()
                                                    },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ContentCopy,
                                                        contentDescription = "Copier nsec",
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val pseudo = currentPrefs?.pseudo?.trim().orEmpty().ifBlank { "Mes Idée" }
                                                    when (PasswordManagerHelper.saveNostrKey(context, pseudo, nsec)) {
                                                        PasswordSaveOutcome.Saved -> Toast.makeText(
                                                            context,
                                                            context.getString(R.string.settings_pm_saved_ok),
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                        PasswordSaveOutcome.Cancelled,
                                                        is PasswordSaveOutcome.Unavailable -> Toast.makeText(
                                                            context,
                                                            context.getString(R.string.settings_pm_cancelled),
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("settings_save_pm_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Lock,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(R.string.settings_nostr_save_pm_button))
                                        }
                                    }
                                }
                            }

                            SettingsGroup(title = stringResource(R.string.settings_nostr_relays_section)) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OutlinedTextField(
                                        value = customRelayInput,
                                        onValueChange = {
                                            customRelayInput = it
                                            customRelayError = null
                                        },
                                        label = { Text(stringResource(R.string.settings_nostr_custom_relay_label)) },
                                        placeholder = { Text(stringResource(R.string.settings_nostr_custom_relay_placeholder)) },
                                        leadingIcon = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                                        trailingIcon = {
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        viewModel.updateCustomRelay(customRelayInput)
                                                            .onSuccess {
                                                                Toast.makeText(
                                                                    context,
                                                                    context.getString(R.string.settings_nostr_custom_relay_saved),
                                                                    Toast.LENGTH_SHORT,
                                                                ).show()
                                                            }
                                                            .onFailure {
                                                                customRelayError = context.getString(
                                                                    R.string.settings_nostr_custom_relay_invalid,
                                                                )
                                                            }
                                                    }
                                                },
                                            ) {
                                                Text(stringResource(R.string.settings_nostr_custom_relay_save))
                                            }
                                        },
                                        singleLine = true,
                                        isError = customRelayError != null,
                                        supportingText = customRelayError?.let { msg ->
                                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_custom_relay_input"),
                                    )

                                    OutlinedButton(
                                        enabled = !nostrStatus.isCheckingRelays,
                                        onClick = { viewModel.checkRelaysHealth() },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_check_relays_button"),
                                    ) {
                                        if (nostrStatus.isCheckingRelays) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.settings_nostr_check_relays))
                                    }

                                    if (nostrStatus.relayHealth.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            nostrStatus.relayHealth.forEach { health ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(8.dp)
                                                            .clip(CircleShape)
                                                            .background(
                                                                if (health.reachable) {
                                                                    MaterialTheme.colorScheme.primary
                                                                } else {
                                                                    MaterialTheme.colorScheme.error
                                                                },
                                                            ),
                                                    )
                                                    Text(
                                                        text = health.url.removePrefix("wss://"),
                                                        style = MaterialTheme.typography.bodySmall.copy(
                                                            fontFamily = JetBrainsMonoFamily,
                                                        ),
                                                        modifier = Modifier.weight(1f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = if (health.reachable) "${health.latencyMs} ms" else "hors ligne",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (health.reachable) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.error
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        Text(
                                            text = stringResource(
                                                R.string.settings_nostr_relays_label,
                                                activeRelays.joinToString(", ") { it.removePrefix("wss://") },
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsGroup(title = stringResource(R.string.settings_nostr_import_section)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        when (val loaded = PasswordManagerHelper.loadNostrKey(context)) {
                                            is PasswordLoadOutcome.Loaded -> {
                                                val res = viewModel.importNostrKey(loaded.keySecret, enableCloud = true)
                                                res.onSuccess {
                                                    if (loaded.pseudo.isNotBlank()) {
                                                        viewModel.updatePseudo(loaded.pseudo)
                                                    }
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.settings_pm_loaded_ok),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }.onFailure {
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.settings_nostr_key_invalid),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                            PasswordLoadOutcome.Cancelled -> Unit
                                            PasswordLoadOutcome.NotFound -> {
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.welcome_pm_not_found),
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            }
                                            is PasswordLoadOutcome.Failed -> {
                                                Toast.makeText(context, loaded.reason, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_load_pm_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_nostr_load_pm_button))
                            }

                            TextButton(
                                onClick = {
                                    importKeyInput = ""
                                    importKeyError = null
                                    showImportDialog = true
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_import_key_dialog_button"),
                            ) {
                                Text(stringResource(R.string.settings_nostr_import_button))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.heightIn(min = 12.dp))
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.settings_nostr_import_button)) },
            text = {
                OutlinedTextField(
                    value = importKeyInput,
                    onValueChange = {
                        importKeyInput = it
                        importKeyError = null
                    },
                    label = { Text(stringResource(R.string.welcome_existing_key_label)) },
                    singleLine = true,
                    isError = importKeyError != null,
                    supportingText = importKeyError?.let { msg ->
                        { Text(msg, color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val res = viewModel.importNostrKey(importKeyInput, enableCloud = true)
                            res.onSuccess {
                                showImportDialog = false
                            }.onFailure {
                                importKeyError = context.getString(R.string.settings_nostr_key_invalid)
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.picker_create_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
