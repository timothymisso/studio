package it.studio2.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.ui.AppViewModel
import it.studio2.ui.theme.LocalStudioColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Backup in una cartella Google Drive (tramite selettore di sistema) e
 * sincronizzazione manuale con il server Docker incluso nel repository.
 */
@Composable
internal fun CloudBackupSection(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val colors = LocalStudioColors.current

    val drivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.selectDriveFolder(uri)
    }

    var serverUrl by remember { mutableStateOf("") }
    var syncToken by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var confirmDriveRestore by remember { mutableStateOf(false) }
    var confirmServerRestore by remember { mutableStateOf(false) }

    LaunchedEffect(settings.syncServerUrl, settings.syncToken) {
        if (serverUrl.isBlank()) serverUrl = settings.syncServerUrl
        if (syncToken.isBlank()) syncToken = settings.syncToken
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(
            icon = Icons.Filled.FolderOpen,
            title = "Google Drive",
            subtitle = "Backup manuale in una cartella cloud",
        ) {
            Text(
                if (settings.driveFolderName.isNotBlank()) "Cartella: ${settings.driveFolderName}"
                else "Nessuna cartella selezionata",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textHi,
            )
            if (settings.driveLastAt.isNotBlank()) {
                Text(
                    "Ultimo backup: ${formatSyncTime(settings.driveLastAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMid,
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { drivePicker.launch(null) },
                shape = RoundedCornerShape(12.dp),
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Scegli cartella Google Drive") }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.backupToDrive() },
                    enabled = !busy && settings.driveFolderUri.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    modifier = Modifier.weight(1f),
                ) { Text("Backup") }
                OutlinedButton(
                    onClick = { confirmDriveRestore = true },
                    enabled = !busy && settings.driveFolderUri.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Ripristina") }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Scegli una cartella in Google Drive dal selettore Android. Il backup viene salvato come studio2-backup-AAAA…zip e restano gli ultimi 5. Contiene PDF, storico e chiavi API in chiaro.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMid,
            )
        }

        SettingsSection(
            icon = Icons.Filled.CloudUpload,
            title = "Server di sincronizzazione",
            subtitle = "Invia e ripristina il backup dal tuo server",
        ) {
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("URL server") },
                placeholder = { Text("https://sync.example.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = syncToken,
                onValueChange = { syncToken = it },
                label = { Text("Token di sincronizzazione") },
                singleLine = true,
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showToken = !showToken }) {
                        Icon(
                            if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showToken) "Nascondi token" else "Mostra token",
                            tint = colors.textLo,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (settings.syncLastAt.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Ultima sincronizzazione: ${formatSyncTime(settings.syncLastAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMid,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.saveSyncSettings(serverUrl, syncToken) },
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Salva") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.uploadToServer(serverUrl, syncToken) },
                    enabled = !busy && serverUrl.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    modifier = Modifier.weight(1f),
                ) { Text("Invia al server") }
                OutlinedButton(
                    onClick = { confirmServerRestore = true },
                    enabled = !busy && serverUrl.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Scarica dal server") }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "L’app resta offline-first: il server viene contattato solo quando premi Invia o Scarica. Invia sostituisce il backup sul server; Scarica sostituisce tutti i dati locali. Usa HTTPS o una rete locale fidata.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMid,
            )
        }
    }

    if (confirmDriveRestore) {
        AlertDialog(
            onDismissRequest = { confirmDriveRestore = false },
            title = { Text("Ripristinare da Google Drive?") },
            text = { Text("I dati locali attuali verranno sostituiti dal backup più recente presente nella cartella selezionata.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDriveRestore = false
                    vm.restoreFromDrive()
                }) { Text("Ripristina") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDriveRestore = false }) { Text("Annulla") }
            },
        )
    }

    if (confirmServerRestore) {
        AlertDialog(
            onDismissRequest = { confirmServerRestore = false },
            title = { Text("Scaricare dal server?") },
            text = { Text("I dati locali attuali verranno sostituiti dall’ultimo backup caricato sul server. Assicurati di non avere modifiche locali non ancora inviate.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmServerRestore = false
                    vm.downloadFromServer(serverUrl, syncToken)
                }) { Text("Scarica e ripristina") }
            },
            dismissButton = {
                TextButton(onClick = { confirmServerRestore = false }) { Text("Annulla") }
            },
        )
    }
}

private fun formatSyncTime(raw: String): String = runCatching {
    Instant.parse(raw).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
}.getOrDefault(raw)
