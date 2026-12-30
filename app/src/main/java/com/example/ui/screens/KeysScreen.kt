package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.KeystoreEntity
import com.example.engine.CreateKeystoreRequest
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun KeysScreen(
    state: ApkForgeUiState,
    keystores: List<KeystoreEntity>,
    viewModel: ApkForgeViewModel,
) {
    val context = LocalContext.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    if (showCreateDialog) {
        CreateKeystoreDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { req ->
                viewModel.createKeystore(req)
                showCreateDialog = false
            },
        )
    }

    val importUri = pendingImportUri
    if (importUri != null) {
        ImportKeystoreDialog(
            onDismiss = { pendingImportUri = null },
            onImport = { label, pwd, alias ->
                viewModel.importKeystoreFromUri(importUri, pwd, label, alias.ifBlank { null })
                pendingImportUri = null
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            StudioCard(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            ) {
                SectionHeader(title = "Keystore Signing Vault", icon = Icons.Filled.Shield)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Generate real RSA-2048 X.509 v3 PKCS#12 keystores on-device or import your existing .jks / .p12 / .bks keys. Passwords are encrypted using AndroidKeyStore AES-256-GCM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_keystore_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create Key")
                    }
                    OutlinedButton(
                        onClick = { importPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_keystore_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import .jks/.p12")
                    }
                }
                val activeProfile = remember(state.scannedProject) { viewModel.activeLanguageProfile() }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { viewModel.generateKeystoreForActiveProject() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_language_keystore_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activeProfile != null) {
                            "Auto-Key for ${activeProfile.name} (${activeProfile.keystoreAlias})"
                        } else {
                            "Auto-Key for Current Language"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item {
            EncryptedKeystoreBackupCard(viewModel = viewModel)
        }

        items(keystores, key = { it.id }) { ks ->
            val isSelected = ks.id == state.selectedKeystoreId || (state.selectedKeystoreId == null && ks.isDefault)
            var showSecretsDialog by remember(ks.id) { mutableStateOf(false) }
            if (showSecretsDialog) {
                var pwdOverride by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { showSecretsDialog = false },
                    title = { Text("GitHub Signing Secrets") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Repo: ${state.cloudAuth.selectedOwner.ifBlank { "not connected" }}/${state.cloudAuth.selectedRepo.ifBlank { "-" }}\n" +
                                    "Encrypts & uploads KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, and KEY_PASSWORD using real libsodium sealed box.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = pwdOverride,
                                onValueChange = { pwdOverride = it },
                                label = { Text("Password override (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (state.secretUploadStatus.isNotBlank()) {
                                Text(
                                    text = state.secretUploadStatus,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.secretUploadStatus.startsWith("Upload failed")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val b64 = viewModel.exportKeystoreBase64(ks)
                                        if (b64 != null) StudioActions.copyText(context, "KEYSTORE_BASE64", b64)
                                        else viewModel.showMessage("Keystore file not found.", isError = true)
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Copy B64", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val bundle = viewModel.buildKeystoreSecretsBundle(ks, pwdOverride.ifBlank { null })
                                        if (bundle != null) StudioActions.shareText(context, "GitHub Secrets (${ks.alias})", bundle)
                                        else viewModel.showMessage("Could not export secrets bundle.", isError = true)
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Share Bundle", maxLines = 1)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = { viewModel.uploadKeystoreSecretsToGitHub(ks, pwdOverride.ifBlank { null }) },
                            enabled = !state.isUploadingSecrets && state.cloudAuth.githubToken.isNotBlank() && state.cloudAuth.selectedRepo.isNotBlank(),
                            modifier = Modifier.testTag("confirm_upload_secrets_${ks.id}"),
                        ) {
                            if (state.isUploadingSecrets) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("Upload to GitHub")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSecretsDialog = false }) { Text("Close") }
                    },
                )
            }
            KeystoreCard(
                entity = ks,
                isSelected = isSelected,
                onSelect = { viewModel.setDefaultKeystore(ks.id) },
                onCopySha256 = { StudioActions.copyText(context, "SHA-256 Fingerprint", ks.sha256Fingerprint) },
                onExport = {
                    StudioActions.shareFile(
                        context,
                        ks.filePath,
                        "application/x-pkcs12",
                        "Export Keystore (${ks.alias})",
                    )
                },
                onUploadSecrets = { showSecretsDialog = true },
                onDelete = { viewModel.deleteKeystore(ks) },
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun KeystoreCard(
    entity: KeystoreEntity,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onCopySha256: () -> Unit,
    onExport: () -> Unit,
    onUploadSecrets: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.US) }

    StudioCard(
        borderColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        (if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary).copy(alpha = 0.14f),
                        RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.VerifiedUser else Icons.Filled.Key,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entity.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "alias: ${entity.alias} · ${entity.format}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isSelected) {
                StatusPill("ACTIVE", MaterialTheme.colorScheme.primary, Icons.Filled.CheckCircle)
            }
        }

        Spacer(Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "CN=${entity.commonName} · Valid until ${dateFmt.format(Date(entity.validUntilMillis))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = "SHA-256: ${entity.sha256Fingerprint.take(47)}…",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entity.keyAlgorithm,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!isSelected) {
                TextButton(onClick = onSelect) {
                    Text("Set Active")
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
            Row {
                IconButton(
                    onClick = onUploadSecrets,
                    modifier = Modifier.testTag("upload_secrets_${entity.id}"),
                ) {
                    Icon(
                        Icons.Filled.CloudUpload,
                        contentDescription = "Export Base64 or upload GitHub Secrets",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onCopySha256) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy SHA-256 fingerprint", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onExport) {
                    Icon(Icons.Filled.Share, contentDescription = "Export keystore", modifier = Modifier.size(18.dp))
                }
                if (!entity.isDefault) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete keystore",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateKeystoreDialog(
    onDismiss: () -> Unit,
    onCreate: (CreateKeystoreRequest) -> Unit,
) {
    var label by remember { mutableStateOf("My Release Key") }
    var alias by remember { mutableStateOf("release") }
    var password by remember { mutableStateOf("") }
    var commonName by remember { mutableStateOf("Developer") }
    var org by remember { mutableStateOf("My Studio") }
    var city by remember { mutableStateOf("Karachi") }
    var country by remember { mutableStateOf("PK") }
    var years by remember { mutableStateOf("25") }
    var keySize by remember { mutableStateOf(2048) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create RSA Keystore") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Key Size:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilterChip(
                        selected = keySize == 2048,
                        onClick = { keySize = 2048 },
                        label = { Text("RSA 2048") },
                        modifier = Modifier.testTag("keystore_size_2048"),
                    )
                    FilterChip(
                        selected = keySize == 4096,
                        onClick = { keySize = 4096 },
                        label = { Text("RSA 4096") },
                        modifier = Modifier.testTag("keystore_size_4096"),
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Keystore Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text("Key Alias") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = commonName,
                    onValueChange = { commonName = it },
                    label = { Text("Full Name (CN)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = org,
                    onValueChange = { org = it },
                    label = { Text("Organization (O)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = city,
                        onValueChange = { city = it },
                        label = { Text("City") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it.take(2).uppercase() },
                        label = { Text("CC") },
                        singleLine = true,
                        modifier = Modifier.width(72.dp),
                    )
                    OutlinedTextField(
                        value = years,
                        onValueChange = { years = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("Yrs") },
                        singleLine = true,
                        modifier = Modifier.width(72.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = alias.isNotBlank() && password.length >= 6,
                onClick = {
                    onCreate(
                        CreateKeystoreRequest(
                            label = label,
                            alias = alias,
                            password = password,
                            commonName = commonName,
                            org = org,
                            locality = city,
                            country = country.ifBlank { "US" },
                            validityYears = years.toIntOrNull()?.coerceIn(1, 50) ?: 25,
                            keySizeBits = keySize,
                        )
                    )
                },
                modifier = Modifier.testTag("confirm_create_keystore_button"),
            ) {
                Text("Generate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ImportKeystoreDialog(
    onDismiss: () -> Unit,
    onImport: (label: String, password: String, alias: String) -> Unit,
) {
    var label by remember { mutableStateOf("Imported Key") }
    var password by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlock Imported Keystore") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Display Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Keystore Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text("Key Alias (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = password.isNotEmpty(),
                onClick = { onImport(label, password, alias) },
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
