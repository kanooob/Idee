package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.nostr.PasswordLoadOutcome
import com.example.nostr.PasswordManagerHelper
import com.example.nostr.PasswordSaveOutcome
import com.example.ui.GeneratedNostrAccount
import com.example.ui.NotesViewModel
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch

@Composable
fun WelcomeScreen(
    viewModel: NotesViewModel,
    onCompleted: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var pseudo by remember { mutableStateOf("") }
    var pseudoError by remember { mutableStateOf<String?>(null) }

    // Manual sign-in fallback state
    var showManualSignIn by remember { mutableStateOf(false) }
    var manualKeyInput by remember { mutableStateOf("") }
    var showManualKeyText by remember { mutableStateOf(false) }
    var keyError by remember { mutableStateOf<String?>(null) }
    var infoBanner by remember { mutableStateOf<String?>(null) }

    // Created account confirmation state
    var createdAccount by remember { mutableStateOf<GeneratedNostrAccount?>(null) }
    var savedInPasswordManager by remember { mutableStateOf(false) }
    var showCreatedSecret by remember { mutableStateOf(true) }
    var codeCopied by remember { mutableStateOf(false) }

    var isBusy by remember { mutableStateOf(false) }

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
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                )
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Hero brand header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.welcome_title),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.welcome_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                AnimatedContent(
                    targetState = createdAccount,
                    label = "welcome_account_step",
                ) { account ->
                    if (account == null) {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            // Pseudo card
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                tonalElevation = 1.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                ) {
                                    OutlinedTextField(
                                        value = pseudo,
                                        onValueChange = {
                                            pseudo = it
                                            pseudoError = null
                                        },
                                        label = { Text(stringResource(R.string.welcome_pseudo_label)) },
                                        placeholder = { Text(stringResource(R.string.welcome_pseudo_placeholder)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.Person,
                                                contentDescription = null,
                                            )
                                        },
                                        singleLine = true,
                                        isError = pseudoError != null,
                                        supportingText = pseudoError?.let { msg ->
                                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("welcome_pseudo_input"),
                                    )
                                }
                            }

                            // Cloud Sign-in & Create Account card
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                tonalElevation = 2.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(13.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Shield,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.welcome_cloud_section_title),
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(R.string.welcome_cloud_section_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }

                                    // 1) Sign in with Password Manager
                                    Button(
                                        enabled = !isBusy,
                                        onClick = {
                                            infoBanner = null
                                            keyError = null
                                            isBusy = true
                                            scope.launch {
                                                when (val outcome = PasswordManagerHelper.loadNostrKey(context)) {
                                                    is PasswordLoadOutcome.Loaded -> {
                                                        val preferredPseudo = pseudo.trim().ifBlank { outcome.pseudo }
                                                        val res = viewModel.signInWithNostrKey(
                                                            pseudoInput = preferredPseudo,
                                                            rawKeyInput = outcome.keySecret,
                                                        )
                                                        res.onSuccess { statusMsg ->
                                                            Toast.makeText(context, statusMsg, Toast.LENGTH_LONG).show()
                                                            isBusy = false
                                                            onCompleted()
                                                        }.onFailure {
                                                            showManualSignIn = true
                                                            keyError = context.getString(R.string.settings_nostr_key_invalid)
                                                            isBusy = false
                                                        }
                                                    }
                                                    PasswordLoadOutcome.Cancelled -> {
                                                        showManualSignIn = true
                                                        isBusy = false
                                                    }
                                                    PasswordLoadOutcome.NotFound -> {
                                                        showManualSignIn = true
                                                        infoBanner = context.getString(R.string.welcome_pm_not_found)
                                                        isBusy = false
                                                    }
                                                    is PasswordLoadOutcome.Failed -> {
                                                        showManualSignIn = true
                                                        infoBanner = outcome.reason
                                                        isBusy = false
                                                    }
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .testTag("welcome_signin_pm_button"),
                                    ) {
                                        if (isBusy && !showManualSignIn) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.Key,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.welcome_signin_pm_button),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }

                                    // Fallback toggle to enter key manually
                                    TextButton(
                                        onClick = {
                                            showManualSignIn = !showManualSignIn
                                            keyError = null
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("welcome_manual_toggle_button"),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.welcome_signin_manual_toggle),
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }

                                    AnimatedVisibility(visible = showManualSignIn) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            if (infoBanner != null) {
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(
                                                        text = infoBanner ?: "",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(12.dp),
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    text = stringResource(R.string.welcome_signin_manual_hint),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }

                                            OutlinedTextField(
                                                value = manualKeyInput,
                                                onValueChange = {
                                                    manualKeyInput = it
                                                    keyError = null
                                                },
                                                label = { Text(stringResource(R.string.welcome_existing_key_label)) },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Lock,
                                                        contentDescription = null,
                                                    )
                                                },
                                                trailingIcon = {
                                                    IconButton(
                                                        onClick = { showManualKeyText = !showManualKeyText },
                                                    ) {
                                                        Icon(
                                                            imageVector = if (showManualKeyText) {
                                                                Icons.Outlined.VisibilityOff
                                                            } else {
                                                                Icons.Outlined.Visibility
                                                            },
                                                            contentDescription = stringResource(R.string.settings_nostr_privkey_label),
                                                        )
                                                    }
                                                },
                                                visualTransformation = if (showManualKeyText) {
                                                    VisualTransformation.None
                                                } else {
                                                    PasswordVisualTransformation()
                                                },
                                                singleLine = true,
                                                isError = keyError != null,
                                                supportingText = keyError?.let { msg ->
                                                    { Text(msg, color = MaterialTheme.colorScheme.error) }
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("welcome_manual_key_input"),
                                            )

                                            OutlinedButton(
                                                enabled = !isBusy,
                                                onClick = {
                                                    if (manualKeyInput.isBlank()) {
                                                        keyError = context.getString(R.string.settings_nostr_key_invalid)
                                                        return@OutlinedButton
                                                    }
                                                    isBusy = true
                                                    scope.launch {
                                                        val res = viewModel.signInWithNostrKey(
                                                            pseudoInput = pseudo,
                                                            rawKeyInput = manualKeyInput,
                                                        )
                                                        res.onSuccess { statusMsg ->
                                                            Toast.makeText(context, statusMsg, Toast.LENGTH_LONG).show()
                                                            isBusy = false
                                                            onCompleted()
                                                        }.onFailure {
                                                            keyError = context.getString(R.string.settings_nostr_key_invalid)
                                                            isBusy = false
                                                        }
                                                    }
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("welcome_manual_signin_submit"),
                                            ) {
                                                if (isBusy) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(18.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                } else {
                                                    Text(stringResource(R.string.welcome_signin_manual_submit))
                                                }
                                            }
                                        }
                                    }

                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(vertical = 2.dp),
                                    )

                                    // 2) Create account button below sign-in
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledTonalButton(
                                            enabled = !isBusy,
                                            onClick = {
                                                val trimmedPseudo = pseudo.trim()
                                                if (trimmedPseudo.isEmpty()) {
                                                    pseudoError = context.getString(R.string.welcome_pseudo_error)
                                                    return@FilledTonalButton
                                                }
                                                isBusy = true
                                                scope.launch {
                                                    val newAccount = viewModel.generateNewAccountKey()
                                                    val saveResult = PasswordManagerHelper.saveNostrKey(
                                                        context = context,
                                                        pseudo = trimmedPseudo,
                                                        nsecKey = newAccount.nsec,
                                                    )
                                                    savedInPasswordManager = saveResult is PasswordSaveOutcome.Saved
                                                    createdAccount = newAccount
                                                    codeCopied = false
                                                    isBusy = false
                                                }
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 52.dp)
                                                .testTag("welcome_create_account_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PersonAdd,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.welcome_create_account_button),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                            )
                                        }
                                        Text(
                                            text = stringResource(R.string.welcome_create_account_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }

                            // Local-only skip option
                            TextButton(
                                enabled = !isBusy,
                                onClick = {
                                    val trimmedPseudo = pseudo.trim()
                                    if (trimmedPseudo.isEmpty()) {
                                        pseudoError = context.getString(R.string.welcome_pseudo_error)
                                        return@TextButton
                                    }
                                    isBusy = true
                                    scope.launch {
                                        viewModel.completeLocalOnboarding(trimmedPseudo)
                                        isBusy = false
                                        onCompleted()
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("welcome_skip_cloud_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.welcome_continue_local_button),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            Text(
                                text = stringResource(R.string.welcome_skip_cloud_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        // Created Account step: PM save status + Copy code + Enter App
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                            tonalElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.welcome_account_created_title),
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (savedInPasswordManager) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = if (savedInPasswordManager) {
                                            stringResource(R.string.welcome_account_saved_pm)
                                        } else {
                                            stringResource(R.string.welcome_account_pm_unavailable)
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (savedInPasswordManager) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }

                                if (!savedInPasswordManager) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val res = PasswordManagerHelper.saveNostrKey(
                                                    context = context,
                                                    pseudo = pseudo.trim().ifBlank { "Mes Idée" },
                                                    nsecKey = account.nsec,
                                                )
                                                if (res is PasswordSaveOutcome.Saved) {
                                                    savedInPasswordManager = true
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.settings_pm_saved_ok),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("welcome_retry_pm_save_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.welcome_account_retry_pm))
                                    }
                                }

                                // Secret code display + Copy button
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.background,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.settings_nostr_privkey_label),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(onClick = { showCreatedSecret = !showCreatedSecret }) {
                                                Icon(
                                                    imageVector = if (showCreatedSecret) {
                                                        Icons.Outlined.VisibilityOff
                                                    } else {
                                                        Icons.Outlined.Visibility
                                                    },
                                                    contentDescription = stringResource(R.string.settings_nostr_privkey_label),
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (showCreatedSecret) {
                                                account.nsec
                                            } else {
                                                "nsec1••••••••••••••••••••••••••••••••••••••••"
                                            },
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = JetBrainsMonoFamily,
                                            ),
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(account.nsec))
                                        codeCopied = true
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.welcome_code_copied_toast),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .testTag("welcome_copy_code_button"),
                                ) {
                                    Icon(
                                        imageVector = if (codeCopied) {
                                            Icons.Outlined.CheckCircle
                                        } else {
                                            Icons.Outlined.ContentCopy
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.welcome_copy_code_button),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }

                                Button(
                                    enabled = !isBusy,
                                    onClick = {
                                        isBusy = true
                                        scope.launch {
                                            viewModel.finalizeCreatedCloudAccount(
                                                pseudo = pseudo,
                                                privKeyHex = account.privKeyHex,
                                            )
                                            isBusy = false
                                            onCompleted()
                                        }
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("welcome_enter_app_button"),
                                ) {
                                    Text(
                                        text = stringResource(R.string.welcome_enter_app_button),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
