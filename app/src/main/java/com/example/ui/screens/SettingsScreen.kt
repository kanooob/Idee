package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UploadFile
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.nostr.NostrCrypto
import com.example.nostr.NostrSyncClient
import com.example.nostr.PasswordLoadOutcome
import com.example.nostr.PasswordManagerHelper
import com.example.nostr.PasswordSaveOutcome
import com.example.ui.NotesViewModel
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: NotesViewModel,
    onBackClick: () -> Unit,
) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val nostrStatus by viewModel.nostrStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val currentPrefs = prefs
    var pseudoInput by remember(currentPrefs?.pseudo) {
        mutableStateOf(currentPrefs?.pseudo ?: "")
    }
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

    val createJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val jsonContent = viewModel.buildJsonExport()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(jsonContent.toByteArray(Charsets.UTF_8))
                        }
                    }
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_export_success),
                        Toast.LENGTH_SHORT,
                    ).show()
                } catch (_: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_export_error),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val openJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val rawJson = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                    }
                    if (rawJson.isNullOrBlank()) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_import_error),
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@launch
                    }
                    viewModel.importFromJson(rawJson)
                        .onSuccess { importedCount ->
                            val msg = if (importedCount > 0) {
                                context.getString(R.string.settings_import_success, importedCount)
                            } else {
                                context.getString(R.string.settings_import_uptodate)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                        .onFailure {
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_import_error),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                } catch (_: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_import_error),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val privBytes = remember(currentPrefs?.nostrPrivKeyHex) {
        currentPrefs?.nostrPrivKeyHex?.let { NostrCrypto.fromHexOrNull(it) }
    }
    val npub = remember(privBytes) {
        privBytes?.let { NostrCrypto.encodeNpub(NostrCrypto.derivePublicKeyXOnly(it)) }
    }
    val nsec = remember(privBytes) {
        privBytes?.let { NostrCrypto.encodeNsec(it) }
    }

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
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 1. Profile / Pseudo section
                    SettingsSectionCard(title = stringResource(R.string.settings_profile_section)) {
                        OutlinedTextField(
                            value = pseudoInput,
                            onValueChange = { pseudoInput = it },
                            label = { Text(stringResource(R.string.settings_pseudo_label)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Person, contentDescription = null)
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_pseudo_input"),
                        )
                        Button(
                            onClick = {
                                if (pseudoInput.isNotBlank()) {
                                    viewModel.updatePseudo(pseudoInput)
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.settings_pseudo_saved),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_save_pseudo_button"),
                        ) {
                            Text(stringResource(R.string.settings_pseudo_save))
                        }
                    }

                    // 2. JSON Export & Import section
                    SettingsSectionCard(title = stringResource(R.string.settings_export_section)) {
                        Text(
                            text = stringResource(R.string.settings_export_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
                                        .format(Date())
                                    createJsonLauncher.launch("mes_idee_$stamp.json")
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_export_json_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_export_json_button))
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val jsonContent = viewModel.buildJsonExport()
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/json"
                                            putExtra(Intent.EXTRA_SUBJECT, "Mes Idée - Export JSON")
                                            putExtra(Intent.EXTRA_TEXT, jsonContent)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(sendIntent, "Partager JSON"),
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_share_json_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = stringResource(R.string.settings_share_json_button),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                openJsonLauncher.launch(
                                    arrayOf("application/json", "text/plain", "*/*"),
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_import_json_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_import_json_button))
                        }
                    }

                    // 3. Nostr Cloud Sync & Password Manager section
                    SettingsSectionCard(title = stringResource(R.string.settings_nostr_section)) {
                        val isNostrEnabled = currentPrefs?.nostrEnabled == true

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_nostr_toggle),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.settings_nostr_toggle_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = isNostrEnabled,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        val generatedOrExistingNsec = viewModel.toggleNostrCloud(enabled)
                                        if (enabled && generatedOrExistingNsec != null && currentPrefs?.nostrPrivKeyHex.isNullOrBlank()) {
                                            val pseudo = pseudoInput.trim().ifBlank { "Mes Idée" }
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

                        AnimatedVisibility(visible = isNostrEnabled && npub != null && nsec != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (npub != null) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.background,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.settings_nostr_pubkey_label),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = npub,
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontFamily = JetBrainsMonoFamily,
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(npub))
                                                    Toast.makeText(context, "npub copié", Toast.LENGTH_SHORT).show()
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.ContentCopy,
                                                    contentDescription = "Copier npub",
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (nsec != null) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.background,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.settings_nostr_privkey_label),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = if (showSecretKey) nsec else "nsec1••••••••••••••••••••••••••",
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontFamily = JetBrainsMonoFamily,
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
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
                                }

                                if (nsec != null) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val pseudo = pseudoInput.trim().ifBlank { "Mes Idée" }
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
                                }

                                OutlinedButton(
                                    enabled = !nostrStatus.isSyncing,
                                    onClick = { viewModel.restoreFromNostrNow() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_nostr_restore_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.settings_nostr_restore_now))
                                }

                                Text(
                                    text = stringResource(
                                        R.string.settings_nostr_relays_label,
                                        NostrSyncClient.DEFAULT_RELAYS.joinToString(", "),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                            is PasswordLoadOutcome.Failed -> {
                                                Toast.makeText(context, loaded.reason, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_load_pm_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.settings_nostr_load_pm_button),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            TextButton(
                                onClick = {
                                    importKeyInput = ""
                                    importKeyError = null
                                    showImportDialog = true
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_import_key_dialog_button"),
                            ) {
                                Text(stringResource(R.string.settings_nostr_import_button))
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_version_label, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(vertical = 8.dp),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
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

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}
