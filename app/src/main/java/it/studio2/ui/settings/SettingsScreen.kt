package it.studio2.ui.settings

import it.studio2.ui.theme.LocalStudioColors

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.audio.GroqStt
import it.studio2.audio.WhisperModelStore
import it.studio2.audio.WhisperModel
import it.studio2.data.db.ProviderEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.ChoiceRow
import it.studio2.ui.components.SelectionChip
import it.studio2.ui.components.StudioCard

/**
 * Tab Settings — provider AI, chiave Groq, audio, prompt personalizzati, backup.
 */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val providers by vm.providers.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    var showProviderForm by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<ProviderEntity?>(null) }

    var groqKey by remember { mutableStateOf("") }
    var ttsSpeed by remember { mutableFloatStateOf(settings.ttsSpeed) }
    var vadThreshold by remember { mutableStateOf(settings.vadThreshold) }
    var examPrompt by remember { mutableStateOf("") }
    var teacherPrompt by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.refreshSettings()
        vm.containerRef.whisperModels.values.forEach { it.refreshState() }
    }

    LaunchedEffect(settings) {
        if (groqKey.isBlank()) groqKey = settings.groqApiKey
        ttsSpeed = settings.ttsSpeed
        vadThreshold = settings.vadThreshold
        if (examPrompt.isBlank()) examPrompt = settings.examPrompt
        if (teacherPrompt.isBlank()) teacherPrompt = settings.teacherPrompt
    }

    if (showProviderForm) {
        ProviderFormScreen(
            vm, editingProvider, providers,
            onBack = { showProviderForm = false },
        )
    } else {
        LazyColumn(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column {
                    Text("Impostazioni", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                    Text("Provider AI, audio e prompt personalizzati", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
            }

            // ── Aspetto ───────────────────────────────────────────────────
            item {
                SettingsSection(icon = Icons.Filled.Palette, title = "Aspetto", subtitle = "Tema dell'app") {
                    ChoiceRow {
                        SelectionChip("Chiaro", settings.theme == "light", onClick = { vm.saveTheme("light") })
                        SelectionChip("Scuro", settings.theme == "dark", onClick = { vm.saveTheme("dark") })
                        SelectionChip("Sistema", settings.theme == "system", onClick = { vm.saveTheme("system") })
                    }
                }
            }

            // ── Provider AI ────────────────────────────────────────────────
            item {
                SettingsSection(icon = Icons.Filled.Lock, title = "Provider AI", subtitle = "Più chiavi con rotazione automatica") {
                    if (providers.isEmpty()) {
                        Text("Nessun provider configurato. Aggiungine uno per usare l'AI.", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            providers.forEach { p ->
                                ProviderCard(
                                    p,
                                    onSelect = { vm.selectProvider(p.id) },
                                    onEdit = { editingProvider = p; showProviderForm = true },
                                    onDelete = { vm.deleteProvider(p.id) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { editingProvider = null; showProviderForm = true },
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Aggiungi provider")
                    }
                }
            }

            item {
                SettingsSection(icon = Icons.Filled.Mic, title = "Dettatura in italiano",
                    subtitle = if (settings.localSttEnabled) {
                        "Whisper trascrive sul telefono. Per la correzione, il provider AI riceve il testo e gli estratti del PDF."
                    } else {
                        "Trascrizione vocale con Groq in Studio, Esame e Insegnante"
                    }) {
                    if (settings.localSttEnabled) {
                        Text(
                            "Stai usando la trascrizione locale: la chiave e il modello Groq non vengono usati. Disattiva «Usa Whisper sul telefono» per riconfigurare Groq.",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalStudioColors.current.textMid,
                        )
                    } else {
                        GroqKeyField(value = groqKey, onValueChange = { groqKey = it }, onSave = { vm.saveGroqKey(groqKey) })
                        Spacer(Modifier.height(14.dp))

                        Text("Modello di trascrizione", color = LocalStudioColors.current.textHi, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Auto usa Turbo con il testo selezionato come contesto.",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalStudioColors.current.textMid,
                        )
                        Spacer(Modifier.height(6.dp))
                        ChoiceRow {
                            SelectionChip(
                                "Auto",
                                settings.groqSttModel == GroqStt.MODEL_AUTO,
                                onClick = { vm.saveGroqSttModel(GroqStt.MODEL_AUTO) },
                            )
                            SelectionChip(
                                "Turbo",
                                settings.groqSttModel == GroqStt.MODEL_TURBO,
                                onClick = { vm.saveGroqSttModel(GroqStt.MODEL_TURBO) },
                            )
                            SelectionChip(
                                "Large v3",
                                settings.groqSttModel == GroqStt.MODEL_LARGE_V3,
                                onClick = { vm.saveGroqSttModel(GroqStt.MODEL_LARGE_V3) },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Anteprima durante la dettatura", color = LocalStudioColors.current.textHi)
                            Text(
                                "La prima bozza parte dopo circa un secondo di voce. Groq invia più richieste online. Allo stop viene trascritto tutto l’audio.",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalStudioColors.current.textMid,
                            )
                        }
                        Switch(
                            checked = settings.sttLive,
                            onCheckedChange = { vm.saveSttLive(it) },
                        )
                    }
                }
            }

            // ── Audio ──────────────────────────────────────────────────────
            item {
                val model = settings.localModel
                val store = vm.containerRef.whisperModels.getValue(model)
                val modelState by androidx.compose.runtime.key(model) { store.state.collectAsStateWithLifecycle() }
                SettingsSection(
                    icon = Icons.Filled.Mic,
                    title = "Trascrizione locale (sperimentale)",
                    subtitle = "Modello consigliato per questo telefono · ${WhisperModel.recommended.label}",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Usa Whisper sul telefono", color = LocalStudioColors.current.textHi)
                            Text(
                                "L’audio resta sul dispositivo. La correzione AI richiede una connessione.",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalStudioColors.current.textMid,
                            )
                        }
                        Switch(
                            checked = settings.localSttEnabled,
                            onCheckedChange = { vm.saveLocalSttEnabled(it) },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    ChoiceRow {
                        WhisperModel.entries.forEach { option ->
                            SelectionChip(
                                option.label, model == option,
                                onClick = { vm.selectWhisperModel(option) },
                            )
                        }
                    }
                    Text(
                        when (model) {
                            WhisperModel.BASE -> "CPU · Modello leggero per telefoni Android ARM64. Ideale per anteprime rapide."
                            WhisperModel.SMALL -> "CPU · Più preciso sui termini tecnici. Le risposte lunghe possono richiedere più tempo."
                            WhisperModel.TURBO -> "NPU · Whisper large-v3-turbo per Snapdragon 8 Elite (Galaxy S25)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalStudioColors.current.textMid,
                    )
                    Spacer(Modifier.height(10.dp))
                    when (val s = modelState) {
                        is WhisperModelStore.State.Ready -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = LocalStudioColors.current.primary,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Modello pronto sul telefono (~${model.installedMb} MB)",
                                    color = LocalStudioColors.current.textHi,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.deleteWhisperModel(model) }) { Text("Elimina modello") }
                        }
                        is WhisperModelStore.State.Downloading -> {
                            val total = if (s.total > 0) s.total else 1L
                            val frac = (s.bytes.toFloat() / total).coerceIn(0f, 1f)
                            Text(
                                "Download in corso… ${(frac * 100).toInt()}%",
                                color = LocalStudioColors.current.textHi,
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                            OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { vm.cancelWhisperModelDownload(model) }) { Text("Annulla download") }
                        }
                        is WhisperModelStore.State.Extracting -> {
                            Text("Estrazione ONNX…", color = LocalStudioColors.current.textHi)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        is WhisperModelStore.State.Error -> {
                            Text(
                                "Errore: ${s.message}",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(6.dp))
                            Button(shape = MaterialTheme.shapes.small, onClick = { vm.startWhisperModelDownload(model) }) { Text("Riprova download") }
                        }
                        WhisperModelStore.State.Idle -> {
                            Text(
                                "Scarica il modello una volta per usarlo offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalStudioColors.current.textMid,
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { vm.startWhisperModelDownload(model) },
                                colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Scarica ${model.label} (${model.downloadMb} MB)")
                            }
                        }
                    }
                }
            }

            // ── Audio ──────────────────────────────────────────────────────
            item {
                SettingsSection(icon = Icons.AutoMirrored.Filled.VolumeUp, title = "Audio", subtitle = "Riproduzione domande e risposte") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Audio abilitato", modifier = Modifier.weight(1f), color = LocalStudioColors.current.textHi)
                        Switch(checked = settings.audioEnabled, onCheckedChange = { vm.saveAudioEnabled(it) })
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Velocità TTS", color = LocalStudioColors.current.textHi, modifier = Modifier.weight(1f))
                            Text(
                                String.format("%.1f×", ttsSpeed),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = LocalStudioColors.current.primary,
                            )
                        }
                        Slider(
                            value = ttsSpeed,
                            onValueChange = { ttsSpeed = it },
                            onValueChangeFinished = { vm.saveTtsSpeed(ttsSpeed) },
                            valueRange = 0.7f..2.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = LocalStudioColors.current.primary,
                                activeTrackColor = LocalStudioColors.current.primary,
                                inactiveTrackColor = LocalStudioColors.current.surfaceHi,
                            ),
                        )
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Soglia di fine parlato", color = LocalStudioColors.current.textHi, modifier = Modifier.weight(1f))
                            Text(
                                "${vadThreshold.toInt()}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = LocalStudioColors.current.primary,
                            )
                        }
                        Text("Per la voce bassa scegli una soglia più bassa. Aumentala se il rumore impedisce lo stop.", style = MaterialTheme.typography.bodySmall)
                        androidx.compose.material3.TextButton(onClick = {
                            vadThreshold = 60.0
                            vm.saveVadThreshold(vadThreshold)
                        }) { Text("Usa soglia per voce bassa · 60") }
                        Slider(
                            value = vadThreshold.toFloat(),
                            onValueChange = { vadThreshold = it.toDouble() },
                            onValueChangeFinished = { vm.saveVadThreshold(vadThreshold) },
                            valueRange = 20f..2000f,
                            colors = SliderDefaults.colors(
                                thumbColor = LocalStudioColors.current.primary,
                                activeTrackColor = LocalStudioColors.current.primary,
                                inactiveTrackColor = LocalStudioColors.current.surfaceHi,
                            ),
                        )
                    }
                }
            }

            // ── Prompt personalizzati ───────────────────────────────────────
            item {
                SettingsSection(icon = Icons.Filled.Edit, title = "Prompt AI", subtitle = "Configura il comportamento dell'esame e del docente") {
                    Text("Questi prompt guidano il dialogo. La ripetizione in Studio e i voti finali usano criteri separati.", style = MaterialTheme.typography.bodySmall)
                    it.studio2.ui.components.CollapsibleSection("Regole aggiunte ai prompt", initiallyExpanded = false) {
                        Text("Esame orale\n" + it.studio2.ai.Prompts.TURN_RULES + "\n\nEsame su una pagina\n" + it.studio2.ai.Prompts.PAGE_RULES + "\n\nInsegnante\n" + it.studio2.ai.Prompts.TEACHER_RULES, style = MaterialTheme.typography.bodySmall)
                    }
                    SettingsPromptField("Prompt esame orale", examPrompt, { examPrompt = it }, { vm.saveExamPrompt(examPrompt) }, "Salva prompt esame")
                    Spacer(Modifier.height(12.dp))
                    SettingsPromptField("Prompt insegnante", teacherPrompt, { teacherPrompt = it }, { vm.saveTeacherPrompt(teacherPrompt) }, "Salva prompt insegnante")
                    TextButton(onClick = { teacherPrompt = it.studio2.ai.Prompts.DEFAULT_TEACHER_PROMPT }) {
                        Text("Carica prompt insegnante predefinito")
                    }
                }
            }

            // ── Backup ─────────────────────────────────────────────────────
            item {
                SettingsSection(icon = Icons.Filled.Folder, title = "Backup", subtitle = "Esporta in ZIP o importa da ZIP e JSON") {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
                    ) { uri ->
                        if (uri != null) vm.exportBackup(uri, context.contentResolver)
                    }
                    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri != null) vm.importBackup(uri, context.contentResolver)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { exportLauncher.launch("studio2-backup.zip") }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Text("Esporta")
                        }
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "application/zip", "application/x-zip-compressed")) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Text("Importa")
                        }
                    }
                    Text("Il backup contiene PDF, storico e chiavi API in chiaro. L’importazione sostituisce tutti i dati locali.", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
            }

            // ── Backup online / sincronizzazione ───────────────────────────
            item { CloudBackupSection(vm) }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** Card di sezione riutilizzabile con icona, titolo e contenuto. */
@Composable
internal fun SettingsSection(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    StudioCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(10.dp), color = LocalStudioColors.current.primary.copy(alpha = 0.14f)) {
                    Icon(icon, contentDescription = null, tint = LocalStudioColors.current.primary, modifier = Modifier.padding(8.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun ProviderCard(
    provider: ProviderEntity,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (provider.isSelected == 1) LocalStudioColors.current.primary.copy(alpha = 0.12f) else LocalStudioColors.current.surfaceHi.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(provider.name, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                        if (provider.isSelected == 1) {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Provider attivo",
                                tint = LocalStudioColors.current.success,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(provider.model, style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                    Text(provider.endpoint, style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textLo, maxLines = 1)
                }
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Modifica provider", tint = LocalStudioColors.current.textMid) }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Elimina provider", tint = LocalStudioColors.current.error) }
            }
            if (provider.isSelected != 1) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onSelect, shape = RoundedCornerShape(10.dp)) {
                    Text("Rendi attivo", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun GroqKeyField(value: String, onValueChange: (String) -> Unit, onSave: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("Chiave API Groq (gsk_…)") },
            singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { show = !show }) {
                    Icon(
                        if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (show) "Nascondi chiave" else "Mostra chiave",
                        tint = LocalStudioColors.current.textLo,
                    )
                }
            },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(onClick = onSave, enabled = value.isNotBlank(), shape = RoundedCornerShape(12.dp)) {
            Text("Salva")
        }
    }
}

@Composable
private fun SettingsPromptField(label: String, value: String, onChange: (String) -> Unit, onSave: () -> Unit, saveLabel: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp), maxLines = 8,
    )
    Spacer(Modifier.height(6.dp))
    val missing = listOf("{pdf_text}", "{history_str}", "{question}", "{user_answer}").filterNot { it in value }
    if (missing.isNotEmpty()) Text("Dati esclusi dal prompt · " + missing.joinToString(), color = MaterialTheme.colorScheme.error)
    Button(onClick = onSave, enabled = value.isNotBlank(), shape = RoundedCornerShape(10.dp)) {
        Text(saveLabel, fontSize = 12.sp)
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Form provider
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun ProviderFormScreen(
    vm: AppViewModel,
    editing: ProviderEntity?,
    providers: List<ProviderEntity>,
    onBack: () -> Unit,
) {
    // Tasto indietro di sistema chiude il form (come la freccia in alto).
    BackHandler { onBack() }

    val context = androidx.compose.ui.platform.LocalContext.current
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var endpoint by remember { mutableStateOf(editing?.endpoint ?: "") }
    var model by remember { mutableStateOf(editing?.model ?: "") }
    var keys by remember { mutableStateOf(it.studio2.ai.AiClient.parseKeys(editing?.apiKeys ?: "[]")) }
    var newKey by remember { mutableStateOf("") }
    var selectNow by remember { mutableStateOf(providers.isEmpty()) }

    fun maskKey(key: String): String =
        if (key.length <= 8) key else key.take(4) + "..." + key.takeLast(4)

    fun applyPreset(type: String) {
        when (type) {
            "gemini" -> {
                name = "Google Gemini"
                endpoint = "https://generativelanguage.googleapis.com/v1beta"
                model = "gemini-2.0-flash"
            }
            "deepseek" -> {
                name = "DeepSeek"
                endpoint = "https://api.deepseek.com/v1"
                model = "deepseek-chat"
            }
            "openai" -> {
                name = "OpenAI"
                endpoint = "https://api.openai.com/v1"
                model = "gpt-4o-mini"
            }
            "custom" -> {
                name = ""
                endpoint = ""
                model = ""
            }
        }
    }

    val fileLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (text != null) {
                val lines = text.removePrefix("\uFEFF").split(Regex("\\r?\\n"))
                    .map { it.trim() }.filter { it.isNotEmpty() }
                val existing = keys.toMutableSet()
                val toAdd = mutableListOf<String>()
                var skipped = 0
                for (line in lines) {
                    if (existing.contains(line)) skipped++
                    else {
                        existing.add(line)
                        toAdd.add(line)
                    }
                }
                if (toAdd.isNotEmpty()) keys = keys + toAdd
                vm.showMessage("Aggiunte ${toAdd.size} chiavi (${skipped} duplicate)")
            }
        }
    }

    fun save() {
        val finalKeys = keys.map { it.trim() }.filter { it.isNotBlank() }
        vm.saveProvider(editing?.id, name, endpoint, model, finalKeys, selectNow)
        onBack()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = LocalStudioColors.current.textHi) }
            Text(
                if (editing == null) "Nuovo provider" else "Modifica provider",
                fontWeight = FontWeight.Bold,
                color = LocalStudioColors.current.textHi,
                style = MaterialTheme.typography.titleLarge,
            )
        }
        HorizontalDivider(color = LocalStudioColors.current.line.copy(alpha = 0.7f))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text("Preset", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textLo)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "gemini" to "Google Gemini",
                        "deepseek" to "DeepSeek",
                        "openai" to "OpenAI",
                        "custom" to "Custom",
                    ).forEach { (type, label) ->
                        OutlinedButton(onClick = { applyPreset(type) }, shape = MaterialTheme.shapes.small) { Text(label) }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Nome") },
                    placeholder = { Text("My Provider") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = endpoint, onValueChange = { endpoint = it },
                    label = { Text("Endpoint URL") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = model, onValueChange = { model = it },
                    label = { Text("Modello") },
                    placeholder = { Text("model-name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("API Keys", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textLo, modifier = Modifier.weight(1f))
                    Text("${keys.size}", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.primary, fontWeight = FontWeight.SemiBold)
                }
            }
            itemsIndexed(keys, key = { index, key -> "$index-$key" }) { _, key ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(8.dp), color = LocalStudioColors.current.surfaceHi.copy(alpha = 0.55f), modifier = Modifier.weight(1f)) {
                        Text(maskKey(key), style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                    IconButton(onClick = { keys = keys - key }) {
                        Icon(Icons.Filled.Close, contentDescription = "Rimuovi chiave", tint = LocalStudioColors.current.error)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newKey, onValueChange = { newKey = it },
                        label = { Text("Incolla una nuova API key…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val k = newKey.trim()
                            if (k.isNotBlank()) {
                                keys = keys + k
                                newKey = ""
                            }
                        },
                        enabled = newKey.trim().isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Aggiungi") }
                    OutlinedButton(
                        onClick = { fileLauncher.launch(arrayOf("text/plain", "*/*")) },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = "Importa da file", modifier = Modifier.size(18.dp))
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rendi attivo subito", modifier = Modifier.weight(1f), color = LocalStudioColors.current.textMid)
                    Switch(checked = selectNow, onCheckedChange = { selectNow = it })
                }
            }
        }

        HorizontalDivider(color = LocalStudioColors.current.line.copy(alpha = 0.7f))
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { save() },
                enabled = name.isNotBlank() && endpoint.isNotBlank() && model.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(48.dp),
            ) { Text("Salva") }
            OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(48.dp)) {
                Text("Annulla")
            }
        }
    }
}
