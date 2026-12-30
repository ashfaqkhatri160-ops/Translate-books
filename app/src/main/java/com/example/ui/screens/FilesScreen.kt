package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.DiagnosticIssue
import com.example.engine.DiagnosticSeverity
import com.example.engine.FileStatus
import com.example.engine.LanguageRegistry
import com.example.engine.ProjectFileEntry
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.StudioTab
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily

private enum class FilesFilter(val label: String) {
    ALL("All"),
    CREATED("Generated"),
    FIXED("Auto-Fixed"),
    UNRESOLVED("Needs Review"),
    ISSUES("Fixes Log"),
}

@Composable
fun FilesScreen(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var filter by remember { mutableStateOf(FilesFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showNewFileDialog by remember { mutableStateOf(false) }
    val project = state.scannedProject

    // Add New File Modal
    if (showNewFileDialog && project != null) {
        NewProjectFileDialog(
            onDismiss = { showNewFileDialog = false },
            onCreate = { path, content ->
                viewModel.addProjectFile(path, content)
                showNewFileDialog = false
            },
        )
    }

    // Inline Code Viewer / Editor Modal
    val editingFile = state.editingFile
    if (editingFile != null) {
        BackHandler { viewModel.closeFileEditor() }
        FileEditorDialog(
            file = editingFile,
            onDismiss = { viewModel.closeFileEditor() },
            onSave = { updated -> viewModel.saveEditedFile(editingFile.path, updated) },
            onDelete = {
                viewModel.deleteProjectFile(editingFile.path)
                viewModel.closeFileEditor()
            },
        )
    }

    if (project == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            StudioCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Text(
                        text = "No Project Loaded Yet",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Load any ZIP or try a built-in sample project to inspect auto-generated files and error fixes.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { viewModel.selectTab(StudioTab.FORGE) },
                        modifier = Modifier.testTag("go_to_forge_button"),
                    ) {
                        Text("Go to Forge Studio")
                    }
                }
            }
        }
        return
    }

    val filteredFiles = remember(project.files, filter, searchQuery) {
        val byTab = when (filter) {
            FilesFilter.ALL -> project.files
            FilesFilter.CREATED -> project.files.filter { it.status == FileStatus.AUTO_CREATED }
            FilesFilter.FIXED -> project.files.filter { it.status == FileStatus.AUTO_FIXED }
            FilesFilter.UNRESOLVED, FilesFilter.ISSUES -> emptyList()
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            byTab
        } else {
            byTab.filter { entry ->
                entry.path.contains(q, ignoreCase = true) ||
                    entry.extension.contains(q, ignoreCase = true) ||
                    (!entry.isBinary && entry.textContent().contains(q, ignoreCase = true))
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionHeader(
                title = project.sourceZipName,
                icon = Icons.Filled.AutoFixHigh,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showNewFileDialog = true },
                            modifier = Modifier.testTag("add_project_file_button"),
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "Add new file",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        TextButton(
                            onClick = { viewModel.rerunAutoFix() },
                            modifier = Modifier.testTag("rerun_autofix_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Re-Repair")
                        }
                    }
                },
            )
            if (filter != FilesFilter.ISSUES && filter != FilesFilter.UNRESOLVED) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search file path, extension, or code…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("files_search_input"),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilesFilter.entries.forEach { f ->
                    val count = when (f) {
                        FilesFilter.ALL -> project.files.size
                        FilesFilter.CREATED -> project.files.count { it.status == FileStatus.AUTO_CREATED }
                        FilesFilter.FIXED -> project.files.count { it.status == FileStatus.AUTO_FIXED }
                        FilesFilter.UNRESOLVED -> project.issues.count { !it.resolved }
                        FilesFilter.ISSUES -> project.issues.size
                    }
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text("${f.label} ($count)") },
                        modifier = Modifier.testTag("files_filter_${f.name.lowercase()}"),
                    )
                }
            }
        }

        if (filter == FilesFilter.ISSUES || filter == FilesFilter.UNRESOLVED) {
            val displayedIssues = if (filter == FilesFilter.UNRESOLVED) {
                project.issues.filter { !it.resolved }
            } else {
                project.issues
            }
            if (filter == FilesFilter.ISSUES) {
                item {
                    val unresolvedErrs = project.unresolvedErrors
                    val unresolvedTotal = project.issues.count { !it.resolved }
                    StudioCard(
                        borderColor = (if (unresolvedErrs > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            .copy(alpha = 0.4f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Deep Source Repair Summary",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${project.resolvedCount} auto-resolved · $unresolvedTotal need review ($unresolvedErrs error(s))",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusPill(
                                text = if (unresolvedErrs > 0) "$unresolvedErrs ERR" else "CLEAN",
                                color = if (unresolvedErrs > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            if (displayedIssues.isEmpty()) {
                item {
                    StudioCard {
                        Text(
                            text = if (filter == FilesFilter.UNRESOLVED) {
                                "No unresolved issues — all automated checks passed!"
                            } else {
                                "No issues detected — project is clean!"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            } else {
                itemsIndexed(displayedIssues, key = { idx, issue -> "${issue.id}_$idx" }) { _, issue ->
                    DiagnosticCard(issue)
                }
            }
        } else if (filteredFiles.isEmpty()) {
            item {
                StudioCard {
                    Text(
                        text = "No files match your filter or search query.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            itemsIndexed(filteredFiles, key = { idx, file -> "${file.path}_$idx" }) { _, file ->
                ProjectFileRow(
                    entry = file,
                    onClick = {
                        if (!file.isBinary) viewModel.openFileEditor(file)
                    },
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun DiagnosticCard(issue: DiagnosticIssue) {
    val accent = when {
        issue.resolved -> MaterialTheme.colorScheme.primary
        issue.severity == DiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
        issue.severity == DiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    val icon = when {
        issue.resolved -> Icons.Filled.CheckCircle
        issue.severity == DiagnosticSeverity.ERROR -> Icons.Filled.ErrorOutline
        issue.severity == DiagnosticSeverity.WARNING -> Icons.Filled.WarningAmber
        else -> Icons.Filled.Info
    }

    StudioCard(borderColor = accent.copy(alpha = 0.35f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = issue.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    StatusPill(
                        text = if (issue.resolved) "RESOLVED" else issue.severity.name,
                        color = accent,
                    )
                }
                Text(
                    text = issue.filePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = issue.resolutionSummary.ifBlank { issue.description },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProjectFileRow(
    entry: ProjectFileEntry,
    onClick: () -> Unit,
) {
    val statusColor = when (entry.status) {
        FileStatus.AUTO_CREATED -> MaterialTheme.colorScheme.primary
        FileStatus.AUTO_FIXED -> MaterialTheme.colorScheme.tertiary
        FileStatus.ORIGINAL -> MaterialTheme.colorScheme.secondary
    }
    val icon = when {
        entry.isBinary && entry.extension in setOf("png", "jpg", "jpeg", "webp") -> Icons.Filled.Image
        entry.extension in setOf("kt", "java", "js", "html", "xml", "css", "kts", "gradle", "json") -> Icons.Filled.Code
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !entry.isBinary, onClick = onClick)
            .testTag("file_row_${entry.displayName}"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (entry.status != FileStatus.ORIGINAL) statusColor.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(statusColor.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = statusColor, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.path,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append("${entry.sizeBytes} B")
                        if (entry.note.isNotBlank()) append(" · ${entry.note}")
                        else if (!entry.isBinary) append(" · tap to edit")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (entry.status) {
                FileStatus.AUTO_CREATED -> StatusPill("NEW", statusColor, Icons.Filled.AddCircle)
                FileStatus.AUTO_FIXED -> StatusPill("FIXED", statusColor, Icons.Filled.AutoFixHigh)
                FileStatus.ORIGINAL -> {}
            }
        }
    }
}

@Composable
private fun NewProjectFileDialog(
    onDismiss: () -> Unit,
    onCreate: (path: String, content: String) -> Unit,
) {
    var path by remember { mutableStateOf("script.js") }
    var content by remember { mutableStateOf("// Created in ApkForge File Studio\n") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add New Project File") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Relative path (e.g. app.py, css/style.css)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_file_path_input"),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Initial content") },
                    minLines = 4,
                    maxLines = 8,
                    textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_file_content_input"),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = path.trim().isNotBlank() && !path.contains(".."),
                onClick = { onCreate(path.trim().removePrefix("/"), content) },
                modifier = Modifier.testTag("confirm_new_file_button"),
            ) {
                Text("Add File")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun FileEditorDialog(
    file: ProjectFileEntry,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var text by remember(file.path) { mutableStateOf(file.textContent()) }
    val langProfile = remember(file.extension) { LanguageRegistry.findByExtension(file.extension) }
    val snippets = remember(langProfile) {
        langProfile?.snippets?.takeIf { it.isNotEmpty() } ?: listOf(
            "Comment" to "// Note",
            "TODO" to "// TODO: Implement",
            "JSON" to "{\n  \"key\": \"value\"\n}",
        )
    }
    val diagnostics = remember(text, file.extension) {
        val issues = mutableListOf<String>()
        var parens = 0; var braces = 0; var brackets = 0
        var inSingle = false; var inDouble = false; var prev = ' '
        for (ch in text) {
            if (ch == '"' && !inSingle && prev != '\\') inDouble = !inDouble
            else if (ch == '\'' && !inDouble && prev != '\\') inSingle = !inSingle
            else if (!inSingle && !inDouble) {
                when (ch) {
                    '(' -> parens++
                    ')' -> parens--
                    '{' -> braces++
                    '}' -> braces--
                    '[' -> brackets++
                    ']' -> brackets--
                }
            }
            prev = ch
        }
        if (parens != 0) issues += "Unbalanced ( ) parentheses ($parens)"
        if (braces != 0) issues += "Unbalanced { } braces ($braces)"
        if (brackets != 0) issues += "Unbalanced [ ] brackets ($brackets)"
        if (inDouble) issues += "Unclosed double quote (\")"
        issues
    }
    val currentWord = remember(text) {
        val tail = text.takeLast(32)
        tail.takeLastWhile { it.isLetterOrDigit() || it == '_' }
    }
    val autoCompletePool = remember(file.extension) {
        when (file.extension.lowercase()) {
            "kt", "kts" -> listOf("fun", "val", "var", "class", "object", "override", "suspend", "remember", "mutableStateOf", "Composable", "TextView", "findViewById", "setContentView", "return", "when")
            "java" -> listOf("public", "private", "class", "void", "static", "final", "Override", "Bundle", "TextView", "Button", "Intent", "findViewById", "setContentView", "return")
            "py" -> listOf("def", "class", "import", "from", "return", "async", "await", "print", "if", "elif", "else", "try", "except")
            "rs" -> listOf("fn", "let", "mut", "struct", "impl", "enum", "match", "println!", "format!", "Result", "Option", "pub")
            "go" -> listOf("package", "func", "import", "struct", "return", "if", "for", "range", "fmt.Println", "err", "nil")
            "cpp", "cc", "c", "h" -> listOf("#include", "int", "void", "std::cout", "std::string", "return", "class", "struct", "auto", "const")
            "dart" -> listOf("Widget", "build", "BuildContext", "StatelessWidget", "StatefulWidget", "Scaffold", "Column", "Row", "Text", "final", "const")
            "cs" -> listOf("using", "namespace", "class", "public", "void", "static", "string", "var", "async", "Task", "Console.WriteLine")
            "js", "ts", "jsx", "tsx" -> listOf("const", "let", "function", "return", "import", "export", "async", "await", "document.getElementById", "addEventListener", "console.log")
            else -> listOf("TODO", "name", "version", "true", "false", "return", "function", "class")
        }
    }
    val matchingSuggestions = remember(currentWord, autoCompletePool) {
        if (currentWord.length >= 2) {
            autoCompletePool.filter { it.startsWith(currentWord, ignoreCase = true) && !it.equals(currentWord, true) }.take(6)
        } else {
            autoCompletePool.take(6)
        }
    }
    val lineNumbers = remember(text) {
        val count = (text.count { it == '\n' } + 1).coerceAtLeast(1)
        (1..count).joinToString("\n")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close editor")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(file.path)
                                if (langProfile != null) append(" · ${langProfile.name}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_file_editor_button"),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete file",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = { onSave(text) },
                        modifier = Modifier.testTag("save_file_editor_button"),
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = langProfile?.let { "${it.name} Keys:" } ?: "Snippets:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    snippets.forEachIndexed { idx, (label, code) ->
                        AssistChip(
                            onClick = {
                                val separator = if (text.isEmpty() || text.endsWith("\n")) "" else "\n"
                                text = "$text$separator$code\n"
                            },
                            label = {
                                Text(
                                    text = "+ $label",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                )
                            },
                            modifier = Modifier.testTag("snippet_chip_$idx"),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (diagnostics.isEmpty()) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (diagnostics.isEmpty()) {
                            "Syntax OK · ${text.count { it == '\n' } + 1} lines"
                        } else {
                            "${diagnostics.size} issue(s): ${diagnostics.first()}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (diagnostics.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (diagnostics.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        AssistChip(
                            onClick = {
                                val repaired = com.example.engine.SourceErrorFixer.repairSourceFile(file.path, text)
                                text = repaired.repairedText
                            },
                            label = { Text("Auto-Fix", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("editor_autofix_button"),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (currentWord.length >= 2) "Match '$currentWord':" else "Autocomplete:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    matchingSuggestions.forEachIndexed { idx, token ->
                        AssistChip(
                            onClick = {
                                text = if (currentWord.length >= 2 && text.endsWith(currentWord)) {
                                    text.dropLast(currentWord.length) + token
                                } else {
                                    text + token
                                }
                            },
                            label = { Text(token, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily)) },
                            modifier = Modifier.testTag("autocomplete_chip_$idx"),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = lineNumbers,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        ),
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                    )
                }
            }
        }
    }
}
