package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.network.LanSocketHelper
import com.example.model.CloudPresets
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkConnectionDialog(
    initial: NetworkConnection? = null,
    onDismiss: () -> Unit,
    onTest: suspend (NetworkConnection) -> Result<String>,
    onSave: (NetworkConnection, openImmediately: Boolean) -> Unit,
    onConnectAndroidCloudPicker: () -> Unit
) {
    var protocol by remember { mutableStateOf(initial?.protocol ?: NetworkProtocol.SMB) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var portText by remember { mutableStateOf((initial?.port ?: protocol.defaultPort).toString()) }
    var shareOrPath by remember {
        mutableStateOf(
            initial?.shareOrPath ?: if (protocol == NetworkProtocol.SMB) "" else "/"
        )
    }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var useTls by remember { mutableStateOf(initial?.useTls ?: (protocol == NetworkProtocol.WEBDAV || protocol == NetworkProtocol.CLOUD_WEBDAV)) }
    var isAnonymous by remember { mutableStateOf(initial?.isAnonymous ?: false) }
    var cloudProviderName by remember { mutableStateOf(initial?.cloudProviderName) }
    var showPassword by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var testResultMessage by remember { mutableStateOf<String?>(null) }
    var testSucceeded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun buildCurrent(): NetworkConnection {
        val parsed = LanSocketHelper.parseHostInput(host)
        val cleanHost = parsed.host.ifBlank { host.trim() }
        val parsedPort = portText.toIntOrNull()?.coerceIn(1, 65535)
            ?: parsed.extractedPort
            ?: protocol.defaultPort
        val effectiveShareOrPath = shareOrPath.trim().ifBlank {
            parsed.extractedShareOrPath ?: if (protocol == NetworkProtocol.SMB) "" else "/"
        }
        return NetworkConnection(
            id = initial?.id ?: 0L,
            name = name.trim().ifBlank { "${protocol.badge} • $cleanHost" },
            protocol = protocol,
            host = cleanHost,
            port = parsedPort,
            shareOrPath = effectiveShareOrPath,
            username = if (isAnonymous) "" else username.trim(),
            password = if (isAnonymous) "" else password,
            useTls = useTls,
            isAnonymous = isAnonymous,
            cloudProviderName = if (protocol == NetworkProtocol.CLOUD_WEBDAV) cloudProviderName ?: "Cloud" else null
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null || initial.id == 0L) "Add Server / Cloud" else "Edit Connection",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Protocol",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NetworkProtocol.entries.forEach { item ->
                        val selected = protocol == item
                        FilterChip(
                            selected = selected,
                            onClick = {
                                protocol = item
                                portText = item.defaultPort.toString()
                                if (item == NetworkProtocol.SMB && shareOrPath == "/") {
                                    shareOrPath = ""
                                } else if (item != NetworkProtocol.SMB && shareOrPath.isBlank()) {
                                    shareOrPath = "/"
                                }
                                useTls = item == NetworkProtocol.WEBDAV || item == NetworkProtocol.CLOUD_WEBDAV
                                if (item != NetworkProtocol.CLOUD_WEBDAV) {
                                    cloudProviderName = null
                                }
                                testResultMessage = null
                            },
                            label = {
                                Text(
                                    text = item.badge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("protocol_chip_${item.name.lowercase()}")
                        )
                    }
                }

                // Cloud Integration options integrated directly under the Cloud protocol tab!
                if (protocol == NetworkProtocol.CLOUD_WEBDAV) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Cloud Integration",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onConnectAndroidCloudPicker()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("dialog_android_cloud_picker_button")
                            ) {
                                Icon(Icons.Rounded.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Google Drive / OneDrive / Dropbox")
                            }

                            Text(
                                text = "Or prefill WebDAV Cloud provider:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CloudPresets.all.filter { !it.useSafPicker }.forEach { preset ->
                                    AssistChip(
                                        onClick = {
                                            name = preset.name
                                            host = preset.defaultHost
                                            portText = preset.defaultPort.toString()
                                            shareOrPath = preset.defaultPath
                                            useTls = true
                                            cloudProviderName = preset.name
                                        },
                                        label = { Text(preset.name) },
                                        modifier = Modifier.testTag("dialog_cloud_preset_${preset.id}")
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name") },
                    placeholder = { Text("e.g. Home NAS or Nextcloud") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("connection_name_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { raw ->
                            host = raw
                            testResultMessage = null
                            if (raw.contains("://") || raw.startsWith("\\\\")) {
                                val parsed = LanSocketHelper.parseHostInput(raw)
                                parsed.extractedPort?.let { portText = it.toString() }
                                parsed.extractedShareOrPath?.let { extractedPath ->
                                    if (shareOrPath.isBlank() || shareOrPath == "/") {
                                        shareOrPath = if (protocol == NetworkProtocol.SMB) extractedPath else "/$extractedPath"
                                    }
                                }
                            }
                        },
                        label = { Text("Host / IP") },
                        placeholder = { Text("192.168.1.50 or nas.local") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.8f)
                            .testTag("connection_host_input")
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = {
                            portText = it.filter { ch -> ch.isDigit() }
                            testResultMessage = null
                        },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("connection_port_input")
                    )
                }

                val currentPortNum = portText.toIntOrNull()
                if (protocol == NetworkProtocol.SMB && currentPortNum != null && currentPortNum !in listOf(445, 139)) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "SMB normally uses port 445 (currently $currentPortNum)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    portText = "445"
                                    testResultMessage = null
                                }
                            ) {
                                Text("Use 445")
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = shareOrPath,
                    onValueChange = {
                        shareOrPath = it
                        testResultMessage = null
                    },
                    label = {
                        Text(if (protocol == NetworkProtocol.SMB) "SMB Share Name (Optional)" else "Remote Path")
                    },
                    placeholder = {
                        Text(if (protocol == NetworkProtocol.SMB) "Leave blank to list all shares" else "/remote.php/dav/files/user/")
                    },
                    supportingText = if (protocol == NetworkProtocol.SMB) {
                        { Text("Leave blank to browse all shared folders on the server, or enter one share name") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("connection_path_input")
                )

                if (protocol.supportsTls) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (protocol == NetworkProtocol.FTP) "Use Explicit FTPS (TLS)" else "Use HTTPS (Encrypted)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = if (useTls) "Encrypted transport enabled" else "Cleartext mode (LAN use only)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = useTls,
                            onCheckedChange = { enabled ->
                                useTls = enabled
                                if (protocol == NetworkProtocol.WEBDAV || protocol == NetworkProtocol.CLOUD_WEBDAV) {
                                    if (portText == "443" && !enabled) portText = "80"
                                    if (portText == "80" && enabled) portText = "443"
                                }
                            },
                            modifier = Modifier.testTag("connection_tls_switch")
                        )
                    }
                }

                if (protocol != NetworkProtocol.SFTP) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Anonymous / Guest Access", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = isAnonymous,
                            onCheckedChange = { isAnonymous = it },
                            modifier = Modifier.testTag("connection_anonymous_switch")
                        )
                    }
                }

                if (!isAnonymous || protocol == NetworkProtocol.SFTP) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text(if (protocol == NetworkProtocol.SMB) "Username (or DOMAIN\\user)" else "Username") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("connection_username_input")
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password"
                                )
                            }
                        },
                        supportingText = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Encrypted via Android Keystore")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("connection_password_input")
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (host.isBlank()) {
                            testSucceeded = false
                            testResultMessage = "Enter a host or IP address first."
                            return@OutlinedButton
                        }
                        testing = true
                        testResultMessage = null
                        scope.launch {
                            val res = onTest(buildCurrent())
                            testing = false
                            res.onSuccess { msg ->
                                testSucceeded = true
                                testResultMessage = msg
                            }.onFailure { err ->
                                testSucceeded = false
                                testResultMessage = err.message ?: "Connection failed."
                            }
                        }
                    },
                    enabled = !testing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_connection_button")
                ) {
                    if (testing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Testing connection...")
                    } else {
                        Text("Test Connection")
                    }
                }

                if (testResultMessage != null) {
                    Surface(
                        color = if (testSucceeded) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        shape = MaterialTheme.shapes.small
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (testSucceeded) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (testSucceeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = testResultMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (testSucceeded) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = { onSave(buildCurrent(), false) },
                    enabled = host.isNotBlank(),
                    modifier = Modifier.testTag("save_connection_button")
                ) {
                    Text("Save")
                }
                Button(
                    onClick = { onSave(buildCurrent(), true) },
                    enabled = host.isNotBlank(),
                    modifier = Modifier.testTag("connect_connection_button")
                ) {
                    Text("Connect")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_connection_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
