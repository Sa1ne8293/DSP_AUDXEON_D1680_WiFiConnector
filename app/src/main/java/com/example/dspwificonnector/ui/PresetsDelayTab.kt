package com.example.dspwificonnector.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.DspLimits
import com.example.dspwificonnector.DspTuningJson
import com.example.dspwificonnector.DspUiState
import com.example.dspwificonnector.ui.theme.AccentCyan
import com.example.dspwificonnector.ui.theme.AccentCyanContainer
import com.example.dspwificonnector.ui.theme.DarkBackground
import com.example.dspwificonnector.ui.theme.DarkOutline
import com.example.dspwificonnector.ui.theme.DarkSurfaceVariant
import com.example.dspwificonnector.ui.theme.StatusAmber
import com.example.dspwificonnector.ui.theme.StatusGreen
import com.example.dspwificonnector.ui.theme.StatusRed
import com.example.dspwificonnector.ui.theme.TextPrimary
import com.example.dspwificonnector.ui.theme.TextSecondary
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PresetsDelayTabContent(
    state: DspUiState,
    isLandscape: Boolean,
    onLoadPreset: (Int) -> Unit,
    onSavePreset: (Int, String) -> Unit,
    onUpdateChannelDelay: (Int, Float) -> Unit,
    onExportJson: () -> String,
    onCopyJson: (String) -> Unit,
    onApplyImportedTuning: (DspTuningJson.ImportedTuning, Boolean) -> Unit
) {
    val context = LocalContext.current
    val canWrite = state.canWrite

    var saveTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) } // (slotNumber 1..6, pIndex 2..7)
    var presetNameInput by remember { mutableStateOf("") }

    var showPasteDialog by remember { mutableStateOf(false) }
    var pasteJsonText by remember { mutableStateOf("") }
    var jsonErrorText by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<DspTuningJson.ImportedTuning?>(null) }
    var applyImportedLabels by remember { mutableStateOf(true) }

    fun handleIncomingJson(rawText: String) {
        val parsed = DspTuningJson.importFromJson(rawText, state.channels)
        parsed.onSuccess { tuning ->
            jsonErrorText = null
            showPasteDialog = false
            applyImportedLabels = tuning.channelLabels.any { it.isNotBlank() }
            pendingImport = tuning
        }.onFailure { err ->
            jsonErrorText = err.message ?: "Invalid JSON tuning"
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val json = onExportJson()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(StandardCharsets.UTF_8))
                }
                Toast.makeText(context, "Tuning exported to JSON", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val rawText = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(StandardCharsets.UTF_8).readText()
                } ?: ""
                handleIncomingJson(rawText)
            } catch (e: Exception) {
                jsonErrorText = "Failed to read file: ${e.message}"
            }
        }
    }

    // Save Preset Overwrite Confirmation
    saveTarget?.let { (slotNum, pIndex) ->
        val isPopulated = state.presetFlags.isSlotPopulated(pIndex)
        AlertDialog(
            onDismissRequest = { saveTarget = null },
            title = {
                Text(
                    text = "Save to Preset $slotNum",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isPopulated) {
                            "Preset $slotNum (pIndex=$pIndex) already contains saved tuning. Overwrite it with current DSP settings?"
                        } else {
                            "Save current DSP settings to Preset $slotNum (pIndex=$pIndex)?"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isPopulated) StatusAmber else TextSecondary
                    )
                    OutlinedTextField(
                        value = presetNameInput,
                        onValueChange = { presetNameInput = it.take(20) },
                        label = { Text("Preset Name (max 20 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSavePreset(pIndex, presetNameInput)
                        saveTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentCyan,
                        contentColor = DarkBackground
                    )
                ) {
                    Text("Overwrite & Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { saveTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Paste JSON Dialog
    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = {
                Text("Paste D1680 Tuning JSON", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Paste JSON matching schema \"d1680_preset_v1\" (proId=20). Values are validated and clamped to hardware limits before applying.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = pasteJsonText,
                        onValueChange = { pasteJsonText = it },
                        label = { Text("JSON Content") },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp, max = 260.dp)
                    )
                    jsonErrorText?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusRed
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { handleIncomingJson(pasteJsonText) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentCyan,
                        contentColor = DarkBackground
                    )
                ) {
                    Text("Validate & Preview", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Import Confirmation Dialog
    pendingImport?.let { imported ->
        val labelsPreview = imported.channelLabels
            .mapIndexedNotNull { idx, lbl -> if (lbl.isNotBlank()) "CH${idx + 1}=$lbl" else null }
            .joinToString(", ")

        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = {
                Text("Apply Imported Tuning?", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "All parameters below will be sent to the live DSP sequentially. Hardware preset slots will NOT be overwritten automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = DarkSurfaceVariant,
                        border = BorderStroke(1.dp, DarkOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Master: %+.1f dB%s • Bass %+.1f / Mid %+.1f / Treble %+.1f",
                                    imported.mainGain.valueDb,
                                    if (imported.mainGain.muted) " (MUTED)" else "",
                                    imported.bassDb,
                                    imported.midDb,
                                    imported.trebleDb
                                ),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                            Text(
                                text = "6 Channels: Gains, Mute/Phase, HPF/LPF, 186 PEQ bands (6×31 via FunId=15), and Delays (FunId=21)",
                                fontSize = 11.sp,
                                color = AccentCyan
                            )
                            if (imported.exportedAt.isNotBlank()) {
                                Text(
                                    text = "Exported: ${imported.exportedAt}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { applyImportedLabels = !applyImportedLabels },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = applyImportedLabels,
                            onCheckedChange = { applyImportedLabels = it }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Also import custom channel labels",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                            if (labelsPreview.isNotBlank()) {
                                Text(
                                    text = labelsPreview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!canWrite) {
                        Text(
                            text = "Connect and sync with the DSP before applying.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusAmber
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onApplyImportedTuning(imported, applyImportedLabels)
                        pendingImport = null
                    },
                    enabled = canWrite,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentCyan,
                        contentColor = DarkBackground
                    )
                ) {
                    Text("Apply to Live DSP", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DevicePresetsCard(
                    state = state,
                    canWrite = canWrite,
                    onLoadPreset = onLoadPreset,
                    onRequestSave = { slotNum, pIndex ->
                        presetNameInput = "Preset $slotNum"
                        saveTarget = slotNum to pIndex
                    }
                )
                ExportImportTuningCard(
                    jsonError = jsonErrorText,
                    onExportFile = {
                        jsonErrorText = null
                        exportFileLauncher.launch(DspTuningJson.suggestedFileName())
                    },
                    onCopyJson = {
                        jsonErrorText = null
                        onCopyJson(onExportJson())
                    },
                    onImportFile = {
                        jsonErrorText = null
                        importFileLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    onOpenPasteDialog = {
                        jsonErrorText = null
                        pasteJsonText = ""
                        showPasteDialog = true
                    }
                )
            }
            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TimeAlignmentCard(
                    state = state,
                    canWrite = canWrite,
                    onUpdateChannelDelay = onUpdateChannelDelay
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DevicePresetsCard(
                state = state,
                canWrite = canWrite,
                onLoadPreset = onLoadPreset,
                onRequestSave = { slotNum, pIndex ->
                    presetNameInput = "Preset $slotNum"
                    saveTarget = slotNum to pIndex
                }
            )
            ExportImportTuningCard(
                jsonError = jsonErrorText,
                onExportFile = {
                    jsonErrorText = null
                    exportFileLauncher.launch(DspTuningJson.suggestedFileName())
                },
                onCopyJson = {
                    jsonErrorText = null
                    onCopyJson(onExportJson())
                },
                onImportFile = {
                    jsonErrorText = null
                    importFileLauncher.launch(arrayOf("application/json", "text/plain"))
                },
                onOpenPasteDialog = {
                    jsonErrorText = null
                    pasteJsonText = ""
                    showPasteDialog = true
                }
            )
            TimeAlignmentCard(
                state = state,
                canWrite = canWrite,
                onUpdateChannelDelay = onUpdateChannelDelay
            )
        }
    }
}

@Composable
private fun ExportImportTuningCard(
    jsonError: String?,
    onExportFile: () -> Unit,
    onCopyJson: () -> Unit,
    onImportFile: () -> Unit,
    onOpenPasteDialog: () -> Unit
) {
    DspSectionCard(
        title = "Export / Import Tuning",
        trailing = {
            Text(
                text = "JSON v1",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onExportFile,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, AccentCyan),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = AccentCyan
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Text("Export File", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onCopyJson,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, DarkOutline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Text("Copy JSON", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onImportFile,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.75f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = StatusGreen
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Text("Import File", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenPasteDialog,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.75f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = StatusAmber
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Text("Paste JSON", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }

            jsonError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusRed
                )
            }
        }
    }
}

@Composable
private fun DevicePresetsCard(
    state: DspUiState,
    canWrite: Boolean,
    onLoadPreset: (Int) -> Unit,
    onRequestSave: (slotNum: Int, pIndex: Int) -> Unit
) {
    DspSectionCard(
        title = "Device Presets (1–6)",
        trailing = {
            Text(
                text = "Boot: ${state.presetFlags.bootPreset} • Mask: 0x%X".format(
                    Locale.US,
                    state.presetFlags.populatedMask
                ),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DspLimits.PRESET_INDICES.forEachIndexed { idx, pIndex ->
                val slotNum = idx + 1
                val populated = state.presetFlags.isSlotPopulated(pIndex)
                val isActive = state.presetFlags.currentPreset == pIndex

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isActive) AccentCyanContainer else DarkSurfaceVariant,
                    border = BorderStroke(1.dp, if (isActive) AccentCyan else DarkOutline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Preset $slotNum (idx $pIndex)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isActive) AccentCyan else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    isActive -> "Active"
                                    populated -> "Populated"
                                    else -> "Empty slot"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    isActive -> AccentCyan
                                    populated -> StatusGreen
                                    else -> TextSecondary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onLoadPreset(pIndex) },
                                enabled = canWrite && populated,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, AccentCyan.copy(alpha = if (canWrite && populated) 1f else 0.3f)),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("Load", fontSize = 12.sp)
                            }
                            Button(
                                onClick = { onRequestSave(slotNum, pIndex) },
                                enabled = canWrite,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DarkBackground,
                                    contentColor = StatusAmber
                                ),
                                border = BorderStroke(1.dp, StatusAmber.copy(alpha = if (canWrite) 0.7f else 0.3f)),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("Save", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeAlignmentCard(
    state: DspUiState,
    canWrite: Boolean,
    onUpdateChannelDelay: (Int, Float) -> Unit
) {
    DspSectionCard(
        title = "Time Alignment (Delays)",
        trailing = {
            Text(
                text = "340 m/s • Mode ${state.delayMode.mode}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.channels.forEach { ch ->
                val delay = ch.delay
                FineSliderRow(
                    label = state.formatChannelLabel(ch.channelIndex),
                    valueText = String.format(
                        Locale.US,
                        "%.2f ms (%.1f cm)",
                        delay.delayMs,
                        delay.delayCm
                    ),
                    value = delay.delayMs,
                    valueRange = DspLimits.DELAY_MIN_MS..DspLimits.DELAY_MAX_MS,
                    step = 0.05f,
                    enabled = canWrite,
                    onValueChange = { raw ->
                        val quantized = (raw * 100f).roundToInt() / 100f
                        onUpdateChannelDelay(ch.channelIndex, quantized)
                    }
                )
            }
        }
    }
}
