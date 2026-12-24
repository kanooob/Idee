package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ProjectEntity
import com.example.ui.NoteEditorViewModel
import com.example.ui.components.ProjectAvatar
import com.example.ui.formatRelativeDateTime
import com.example.ui.markdown.MarkdownDocument
import java.text.Normalizer
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    onNoteSaved: () -> Unit,
    onNavigateBack: (targetProjectId: Long?) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val projects by viewModel.allProjects.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val contentFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current

    var showProjectSheet by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showTopMenu by remember { mutableStateOf(false) }
    var justCopied by remember { mutableStateOf(false) }
    var pendingEmptyLineFocus by remember { mutableIntStateOf(0) }

    LaunchedEffect(pendingEmptyLineFocus) {
        if (pendingEmptyLineFocus > 0) {
            contentFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    LaunchedEffect(justCopied) {
        if (justCopied) {
            delay(1500L)
            justCopied = false
        }
    }

    val copyAllNoteText: () -> Unit = {
        val cleanTitle = uiState.title.trim()
        val fullText = formatNoteTextForClipboard(
            title = uiState.title,
            content = uiState.content.text,
        )
        if (fullText.isEmpty()) {
            Toast.makeText(
                context,
                context.getString(R.string.editor_nothing_to_copy_toast),
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(cleanTitle.ifEmpty { "note" }, fullText))
            justCopied = true
            Toast.makeText(
                context,
                context.getString(R.string.editor_text_copied_toast),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.autoSaveOnBackground()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val handleExit = { showToast: Boolean ->
        viewModel.saveAndExit { savedProjectName, resolvedProjectId ->
            if (savedProjectName != null) {
                onNoteSaved()
                if (showToast) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.saved_to_project_toast, savedProjectName),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            onNavigateBack(resolvedProjectId)
        }
    }

    BackHandler {
        handleExit(false)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxSize(),
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                IconButton(
                    onClick = { handleExit(false) },
                    modifier = Modifier.testTag("editor_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (uiState.selectedProjectName != null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { showProjectSheet = true }
                        .testTag("editor_project_selector_button"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (uiState.selectedProjectName != null) {
                            ProjectAvatar(
                                iconKey = uiState.selectedProjectIconKey,
                                imageBase64 = uiState.selectedProjectImageBase64,
                                isDefaultOther = uiState.selectedProjectIsDefaultOther,
                                size = 22.dp,
                                cornerRadius = 6.dp,
                                iconSize = 15.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = uiState.selectedProjectName
                                ?: stringResource(R.string.editor_choose_project),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (uiState.selectedProjectName != null) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = if (uiState.selectedProjectName != null) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                IconButton(
                    onClick = copyAllNoteText,
                    modifier = Modifier.testTag("editor_copy_text_button"),
                ) {
                    Icon(
                        imageVector = if (justCopied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy_note_text),
                        tint = if (justCopied) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }

                Box {
                    IconButton(
                        onClick = { showTopMenu = true },
                        modifier = Modifier.testTag("editor_more_options_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = showTopMenu,
                        onDismissRequest = { showTopMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (uiState.isPreviewMode) {
                                        stringResource(R.string.cd_edit_markdown)
                                    } else {
                                        stringResource(R.string.cd_preview_markdown)
                                    },
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (uiState.isPreviewMode) {
                                        Icons.Outlined.Edit
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showTopMenu = false
                                if (!uiState.isPreviewMode) {
                                    keyboardController?.hide()
                                }
                                viewModel.togglePreviewMode()
                            },
                            modifier = Modifier.testTag("editor_toggle_preview_button"),
                        )

                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (uiState.isNotDone) {
                                        stringResource(R.string.note_option_mark_done)
                                    } else {
                                        stringResource(R.string.note_option_mark_not_done)
                                    },
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (uiState.isNotDone) {
                                        Icons.Outlined.CheckCircleOutline
                                    } else {
                                        Icons.Outlined.PendingActions
                                    },
                                    contentDescription = null,
                                    tint = if (uiState.isNotDone) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.tertiary
                                    },
                                )
                            },
                            onClick = {
                                showTopMenu = false
                                viewModel.toggleNotDone { markedNotDone ->
                                    val msgRes = if (markedNotDone) {
                                        R.string.note_marked_not_done_toast
                                    } else {
                                        R.string.note_marked_done_toast
                                    }
                                    Toast.makeText(
                                        context,
                                        context.getString(msgRes),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.testTag("editor_toggle_not_done_button"),
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.cd_save_note)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = {
                                showTopMenu = false
                                handleExit(true)
                            },
                            modifier = Modifier.testTag("editor_save_button"),
                        )

                        if (uiState.noteId != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.cd_delete_note),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showTopMenu = false
                                    showDeleteDialog = true
                                },
                                modifier = Modifier.testTag("editor_delete_button"),
                            )
                        }
                    }
                }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        },
        bottomBar = {
            if (!uiState.isPreviewMode) {
                MarkdownToolbar(
                    canUndo = uiState.canUndo,
                    canRedo = uiState.canRedo,
                    onBoldClick = { viewModel.insertMarkdownSnippet("**", "**") },
                    onItalicClick = { viewModel.insertMarkdownSnippet("*", "*") },
                    onBulletClick = { viewModel.insertMarkdownSnippet("- ", linePrefix = true) },
                    onTaskClick = { viewModel.insertMarkdownSnippet("- [ ] ", linePrefix = true) },
                    onQuoteClick = { viewModel.insertMarkdownSnippet("> ", linePrefix = true) },
                    onUndoClick = { viewModel.undo() },
                    onRedoClick = { viewModel.redo() },
                )
            } else {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                        ),
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                ),
        ) {
            val verticalScroll = rememberScrollState()
            val noteLineHeightSp = 28.sp
            val fallbackLineHeightPx = with(density) { noteLineHeightSp.toPx() }
            val guideLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            val noteTextStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = noteLineHeightSp,
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.None,
                ),
                platformStyle = PlatformTextStyle(
                    includeFontPadding = false,
                ),
            )
            var contentTextLayout by remember { mutableStateOf<TextLayoutResult?>(null) }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(verticalScroll)
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            ) {
                if (uiState.isNotDone) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier
                            .padding(bottom = 10.dp)
                            .testTag("editor_not_done_chip"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PendingActions,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(R.string.note_not_done_badge),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }

                if (uiState.isPreviewMode) {
                    Text(
                        text = uiState.title.ifBlank {
                            stringResource(R.string.editor_untitled_note)
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (uiState.title.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        softWrap = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (uiState.content.text.isBlank()) {
                        Text(
                            text = stringResource(R.string.editor_preview_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            softWrap = true,
                        )
                    } else {
                        MarkdownDocument(
                            markdown = uiState.content.text,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    val sentenceKeyboardOptions = remember {
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            autoCorrectEnabled = true,
                            keyboardType = KeyboardType.Text,
                        )
                    }

                    BasicTextField(
                        value = uiState.title,
                        onValueChange = viewModel::updateTitle,
                        textStyle = MaterialTheme.typography.headlineMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        keyboardOptions = sentenceKeyboardOptions,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_title_input"),
                        decorationBox = { innerTextField ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (uiState.title.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.editor_title_placeholder),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Ruled notebook page: every line is positioned directly from the measured
                    // TextLayoutResult line bottoms so text and rulings stay strictly aligned.
                    val effectiveStepPx = contentTextLayout?.let { layout ->
                        if (layout.lineCount > 0) {
                            (layout.getLineBottom(0) - layout.getLineTop(0)).takeIf { it > 1f }
                        } else {
                            null
                        }
                    } ?: fallbackLineHeightPx

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                val strokePx = 1.dp.toPx()
                                val halfStroke = strokePx / 2f
                                val layout = contentTextLayout
                                val step = if (layout != null && layout.lineCount > 0) {
                                    val firstHeight = layout.getLineBottom(0) - layout.getLineTop(0)
                                    if (firstHeight > 1f) firstHeight else fallbackLineHeightPx
                                } else {
                                    fallbackLineHeightPx
                                }.coerceAtLeast(20f)

                                var lastLineBottom = 0f
                                if (layout != null && layout.lineCount > 0) {
                                    for (i in 0 until layout.lineCount) {
                                        val bottom = layout.getLineBottom(i)
                                        val drawY = bottom - halfStroke
                                        if (drawY in 0f..size.height) {
                                            drawLine(
                                                color = guideLineColor,
                                                start = Offset(0f, drawY),
                                                end = Offset(size.width, drawY),
                                                strokeWidth = strokePx,
                                            )
                                        }
                                        lastLineBottom = bottom
                                    }
                                }

                                var y = if (lastLineBottom > 0f) {
                                    lastLineBottom + step
                                } else {
                                    step
                                }
                                while (y < size.height) {
                                    val drawY = y - halfStroke
                                    drawLine(
                                        color = guideLineColor,
                                        start = Offset(0f, drawY),
                                        end = Offset(size.width, drawY),
                                        strokeWidth = strokePx,
                                    )
                                    y += step
                                }
                            },
                    ) {
                        BasicTextField(
                            value = uiState.content,
                            onValueChange = viewModel::updateContent,
                            textStyle = noteTextStyle,
                            keyboardOptions = sentenceKeyboardOptions,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            onTextLayout = { contentTextLayout = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(contentFocusRequester)
                                .testTag("editor_content_input"),
                            decorationBox = { innerTextField ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (uiState.content.text.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.editor_content_placeholder),
                                            style = noteTextStyle.copy(
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                            ),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 460.dp)
                                .pointerInput(effectiveStepPx) {
                                    detectTapGestures { tapOffset ->
                                        val extraLines = ((tapOffset.y / effectiveStepPx.coerceAtLeast(20f)).toInt() + 1)
                                            .coerceIn(1, 50)
                                        viewModel.jumpToEmptyLine(extraLines)
                                        pendingEmptyLineFocus++
                                    }
                                }
                                .testTag("editor_empty_lines_tap_area"),
                        )
                    }
                }
            }
        }
    }

    if (showProjectSheet) {
        ProjectPickerBottomSheet(
            projects = projects,
            selectedProjectId = uiState.selectedProjectId,
            errorMessage = uiState.projectError,
            onDismiss = {
                viewModel.clearProjectError()
                showProjectSheet = false
            },
            onSelectProject = { project ->
                viewModel.selectProject(project)
                showProjectSheet = false
            },
            onCreateProject = { name ->
                viewModel.createAndSelectProject(name) {
                    showProjectSheet = false
                }
            },
            onClearError = viewModel::clearProjectError,
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.delete_note_dialog_title)) },
            text = { Text(stringResource(R.string.delete_note_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.deleteNote(onDeleted = onNavigateBack)
                    },
                    modifier = Modifier.testTag("confirm_delete_note_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    modifier = Modifier.testTag("cancel_delete_note_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun MarkdownToolbar(
    canUndo: Boolean,
    canRedo: Boolean,
    onBoldClick: () -> Unit,
    onItalicClick: () -> Unit,
    onBulletClick: () -> Unit,
    onTaskClick: () -> Unit,
    onQuoteClick: () -> Unit,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                    ),
                ),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBoldClick,
                        modifier = Modifier.testTag("md_btn_bold"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatBold,
                            contentDescription = stringResource(R.string.md_action_bold),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onItalicClick,
                        modifier = Modifier.testTag("md_btn_italic"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatItalic,
                            contentDescription = stringResource(R.string.md_action_italic),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onBulletClick,
                        modifier = Modifier.testTag("md_btn_list"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                            contentDescription = stringResource(R.string.md_action_list),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onTaskClick,
                        modifier = Modifier.testTag("md_btn_task"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckBox,
                            contentDescription = stringResource(R.string.md_action_task),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onQuoteClick,
                        modifier = Modifier.testTag("md_btn_quote"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FormatQuote,
                            contentDescription = stringResource(R.string.md_action_quote),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                VerticalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .height(22.dp)
                        .padding(horizontal = 2.dp),
                )

                IconButton(
                    enabled = canUndo,
                    onClick = onUndoClick,
                    modifier = Modifier.testTag("md_btn_undo"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = stringResource(R.string.md_action_undo),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    enabled = canRedo,
                    onClick = onRedoClick,
                    modifier = Modifier.testTag("md_btn_redo"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = stringResource(R.string.md_action_redo),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectPickerBottomSheet(
    projects: List<ProjectEntity>,
    selectedProjectId: Long?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSelectProject: (ProjectEntity) -> Unit,
    onCreateProject: (String) -> Unit,
    onClearError: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var projectQuery by remember { mutableStateOf("") }
    val trimmedQuery = projectQuery.trim()
    val filteredProjects = remember(projects, trimmedQuery) {
        filterProjectsByQuery(projects, trimmedQuery)
    }
    val exactMatch = remember(projects, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            null
        } else {
            projects.firstOrNull { it.name.trim().equals(trimmedQuery, ignoreCase = true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.picker_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = projectQuery,
                    onValueChange = { updated ->
                        projectQuery = updated
                        if (errorMessage != null) onClearError()
                    },
                    label = { Text(stringResource(R.string.picker_new_project_label)) },
                    placeholder = { Text(stringResource(R.string.picker_new_project_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon = if (projectQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = {
                                    projectQuery = ""
                                    if (errorMessage != null) onClearError()
                                },
                                modifier = Modifier.testTag("clear_project_query_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.picker_clear_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    isError = errorMessage != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (exactMatch != null) {
                                onSelectProject(exactMatch)
                            } else if (trimmedQuery.isNotEmpty()) {
                                onCreateProject(trimmedQuery)
                            }
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("new_project_name_input"),
                )

                Button(
                    onClick = {
                        if (exactMatch != null) {
                            onSelectProject(exactMatch)
                        } else {
                            onCreateProject(projectQuery)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("create_project_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.picker_create_button))
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text(
                text = if (trimmedQuery.isEmpty()) {
                    stringResource(R.string.picker_existing_header)
                } else {
                    stringResource(R.string.picker_existing_header_count, filteredProjects.size)
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            if (trimmedQuery.isNotEmpty() && filteredProjects.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("picker_empty_search_state"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.picker_search_empty_title, trimmedQuery),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.picker_search_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = filteredProjects,
                        key = { it.id },
                    ) { project ->
                        val isSelected = project.id == selectedProjectId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.background
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelectProject(project) }
                                .testTag("picker_project_item_${project.id}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ProjectAvatar(
                                    iconKey = project.iconKey,
                                    imageBase64 = project.imageBase64,
                                    isDefaultOther = project.isDefaultOther,
                                    size = 34.dp,
                                    cornerRadius = 10.dp,
                                    iconSize = 19.dp,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = formatRelativeDateTime(project.updatedAt),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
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

private val COMBINING_DIACRITICS_REGEX = Regex("\\p{Mn}+")

internal fun filterProjectsByQuery(
    projects: List<ProjectEntity>,
    query: String,
): List<ProjectEntity> {
    val normalizedQuery = normalizeProjectSearchText(query)
    if (normalizedQuery.isEmpty()) return projects

    val prefixMatches = mutableListOf<ProjectEntity>()
    val substringMatches = mutableListOf<ProjectEntity>()
    for (project in projects) {
        val normalizedName = normalizeProjectSearchText(project.name)
        when {
            normalizedName.startsWith(normalizedQuery) -> prefixMatches.add(project)
            normalizedName.contains(normalizedQuery) -> substringMatches.add(project)
        }
    }
    return prefixMatches + substringMatches
}

private fun normalizeProjectSearchText(value: String): String {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return ""
    val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
    return COMBINING_DIACRITICS_REGEX.replace(decomposed, "").lowercase(Locale.ROOT)
}

internal fun formatNoteTextForClipboard(title: String, content: String): String {
    val normalizedTitle = title.replace("\r\n", "\n").replace('\r', '\n')
    val normalizedContent = content.replace("\r\n", "\n").replace('\r', '\n')

    val hasTitle = normalizedTitle.isNotBlank()
    val hasContent = normalizedContent.isNotBlank()

    if (!hasTitle && !hasContent) return ""

    val cleanTitle = normalizedTitle.trim()
    val cleanBody = normalizedContent
        .lines()
        .dropWhile { it.isBlank() }
        .dropLastWhile { it.isBlank() }
        .joinToString("\n")
        .trimEnd()

    return when {
        hasTitle && hasContent -> {
            val trailingTitleNewlines = normalizedTitle
                .substring(normalizedTitle.indexOfLast { !it.isWhitespace() } + 1)
                .count { it == '\n' }
            val leadingContentNewlines = normalizedContent
                .substring(0, normalizedContent.indexOfFirst { !it.isWhitespace() })
                .count { it == '\n' }
            val totalExtraNewlines = trailingTitleNewlines + leadingContentNewlines
            val separator = if (totalExtraNewlines > 0) {
                "\n".repeat(totalExtraNewlines + 1)
            } else {
                "\n\n"
            }
            "$cleanTitle$separator$cleanBody"
        }
        hasTitle -> cleanTitle
        else -> cleanBody
    }
}
