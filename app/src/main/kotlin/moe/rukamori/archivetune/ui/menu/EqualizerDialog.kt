/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.menu

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.playback.AudioOutputDeviceInfo
import moe.rukamori.archivetune.playback.EqProfile
import moe.rukamori.archivetune.playback.EqProfilesPayload
import moe.rukamori.archivetune.playback.SoftwareEqDefaults
import moe.rukamori.archivetune.ui.menu.equalizer.AutoEqSearchDialog
import moe.rukamori.archivetune.ui.menu.equalizer.EqualizerDialogContent
import moe.rukamori.archivetune.ui.menu.equalizer.EqualizerManageProfilesDialog
import moe.rukamori.archivetune.ui.menu.equalizer.EqualizerSaveProfileDialog
import moe.rukamori.archivetune.ui.menu.equalizer.applyProfileToEqualizer
import moe.rukamori.archivetune.ui.menu.equalizer.decodeBandLevelsMb
import moe.rukamori.archivetune.ui.menu.equalizer.decodeDeviceProfilesMap
import moe.rukamori.archivetune.ui.menu.equalizer.decodeProfilesPayload
import moe.rukamori.archivetune.ui.menu.equalizer.encodeBandLevelsMb
import moe.rukamori.archivetune.ui.menu.equalizer.encodeDeviceProfilesMap
import moe.rukamori.archivetune.ui.menu.equalizer.encodeProfilesPayload
import moe.rukamori.archivetune.ui.menu.equalizer.encodeSystemEqPresetJson
import java.util.UUID
import moe.rukamori.archivetune.ui.menu.equalizer.rememberEqualizerExportLauncher
import moe.rukamori.archivetune.ui.menu.equalizer.rememberEqualizerImportLauncher
import moe.rukamori.archivetune.ui.menu.equalizer.rememberEqualizerState
import moe.rukamori.archivetune.ui.menu.equalizer.resampleLevelsByIndex
import moe.rukamori.archivetune.ui.menu.equalizer.resolveProfileTitleAndSubtitle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerDialog(
    onDismiss: () -> Unit,
    openSystemEqualizer: () -> Unit,
) {
    val context = LocalContext.current
    val playerConnection = LocalPlayerConnection.current
    val serviceCapsState = playerConnection?.service?.eqCapabilities?.collectAsStateWithLifecycle()
    val activeDeviceState = playerConnection?.service?.activeOutputDevice?.collectAsStateWithLifecycle()
    val activeDevice =
        activeDeviceState?.value
            ?: AudioOutputDeviceInfo(id = "speaker:default", name = "Phone Speaker", kind = "Speaker")

    val eqState = rememberEqualizerState()

    val caps = serviceCapsState?.value ?: SoftwareEqDefaults.capabilities
    val bandCount = caps.bandCount
    val minMb = caps.minBandLevelMb
    val maxMb = caps.maxBandLevelMb

    var outputGainLocal by rememberSaveable { mutableIntStateOf(eqState.outputGainMb) }
    LaunchedEffect(eqState.outputGainMb) { outputGainLocal = eqState.outputGainMb }

    var volumeBoostLocal by rememberSaveable { mutableIntStateOf(eqState.volumeBoostPercent) }
    LaunchedEffect(eqState.volumeBoostPercent) { volumeBoostLocal = eqState.volumeBoostPercent }

    var spatialStrengthLocal by rememberSaveable { mutableIntStateOf(eqState.spatialStrength) }
    LaunchedEffect(eqState.spatialStrength) { spatialStrengthLocal = eqState.spatialStrength }

    var reverbMixLocal by rememberSaveable { mutableIntStateOf(eqState.reverbMix) }
    LaunchedEffect(eqState.reverbMix) { reverbMixLocal = eqState.reverbMix }

    var reverbRoomLocal by rememberSaveable { mutableIntStateOf(eqState.reverbRoomSize) }
    LaunchedEffect(eqState.reverbRoomSize) { reverbRoomLocal = eqState.reverbRoomSize }

    var showTempoPitchDialog by rememberSaveable { mutableStateOf(false) }

    var bassBoostStrengthLocal by rememberSaveable { mutableIntStateOf(eqState.bassBoostStrength) }
    LaunchedEffect(eqState.bassBoostStrength) { bassBoostStrengthLocal = eqState.bassBoostStrength }

    var virtualizerStrengthLocal by rememberSaveable { mutableIntStateOf(eqState.virtualizerStrength) }
    LaunchedEffect(eqState.virtualizerStrength) { virtualizerStrengthLocal = eqState.virtualizerStrength }

    var bandLevelsMb by remember { mutableStateOf<List<Int>>(emptyList()) }
    LaunchedEffect(eqState.bandLevelsRaw, bandCount) {
        bandLevelsMb = resampleLevelsByIndex(decodeBandLevelsMb(eqState.bandLevelsRaw), bandCount)
    }

    val profiles = remember(eqState.customProfilesJson) { decodeProfilesPayload(eqState.customProfilesJson).profiles }
    val deviceProfilesMap = remember(eqState.deviceProfilesJson) { decodeDeviceProfilesMap(eqState.deviceProfilesJson) }
    val assignedDeviceProfileId = deviceProfilesMap[activeDevice.id]
    val assignedDeviceProfileTitle =
        remember(assignedDeviceProfileId, caps.systemPresets, profiles) {
            assignedDeviceProfileId?.let { id ->
                when {
                    id == "flat" -> "Flat"
                    id.startsWith("system:") ->
                        id.removePrefix("system:").toIntOrNull()?.let { caps.systemPresets.getOrNull(it) }
                    id.startsWith("profile:") -> {
                        val pid = id.removePrefix("profile:")
                        profiles.firstOrNull { it.id == pid }?.name
                    }
                    else -> null
                }
            }
        }
    val (currentProfileTitle, currentProfileSupportingText) =
        resolveProfileTitleAndSubtitle(
            selectedProfileId = eqState.selectedProfileId,
            systemPresets = caps.systemPresets,
            profiles = profiles,
            flatString = stringResource(R.string.eq_flat),
            manualString = stringResource(R.string.eq_manual),
            customProfileString = stringResource(R.string.eq_custom_profile),
            systemPresetString = stringResource(R.string.eq_system_preset),
            profileHintString = stringResource(R.string.eq_profile_hint),
        )

    val coroutineScope = rememberCoroutineScope()
    var showAutoEqDialog by rememberSaveable { mutableStateOf(false) }
    var showSaveProfileDialog by rememberSaveable { mutableStateOf(false) }
    var showManageProfilesDialog by rememberSaveable { mutableStateOf(false) }
    var pendingExportProfileJson by rememberSaveable { mutableStateOf<String?>(null) }

    val exportFileLauncher =
        rememberEqualizerExportLauncher(
            pendingJsonProvider = { pendingExportProfileJson },
            onClearPendingJson = { pendingExportProfileJson = null },
            coroutineScope = coroutineScope,
            context = context,
        )

    val importFileLauncher =
        rememberEqualizerImportLauncher(
            profiles = profiles,
            coroutineScope = coroutineScope,
            context = context,
            onImportApplied = { firstImported, updatedPayload, count ->
                applyProfileToEqualizer(eqState, firstImported, updatedPayload)
                android.widget.Toast
                    .makeText(
                        context,
                        context.getString(R.string.eq_import_success, count),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
            },
        )

    AutoEqSearchDialog(
        isVisible = showAutoEqDialog,
        onApplyProfile = { autoEqProfile ->
            val updatedPayload =
                EqProfilesPayload(
                    profiles =
                        (profiles.filterNot { it.id == autoEqProfile.id } + autoEqProfile)
                            .sortedBy { it.name.lowercase() },
                )
            applyProfileToEqualizer(eqState, autoEqProfile, updatedPayload)
        },
        onImportFileClick = {
            showAutoEqDialog = false
            importFileLauncher.launch(arrayOf("text/plain", "application/json", "*/*"))
        },
        onDismiss = { showAutoEqDialog = false },
    )

    EqualizerSaveProfileDialog(
        isVisible = showSaveProfileDialog,
        profiles = profiles,
        bandCenterFreqHz = caps.centerFreqHz,
        bandLevelsMb = bandLevelsMb,
        outputGainMb = eqState.outputGainMb,
        bassBoostStrength = eqState.bassBoostStrength,
        virtualizerStrength = eqState.virtualizerStrength,
        onSaveProfile = { newProfile, updatedPayload, filename ->
            eqState.setCustomProfilesJson(encodeProfilesPayload(updatedPayload))
            eqState.setSelectedProfileId("profile:${newProfile.id}")
            pendingExportProfileJson = encodeProfilesPayload(EqProfilesPayload(listOf(newProfile)))
            exportFileLauncher.launch(filename)
        },
        onDismiss = { showSaveProfileDialog = false },
    )

    EqualizerManageProfilesDialog(
        isVisible = showManageProfilesDialog,
        profiles = profiles,
        selectedProfileId = eqState.selectedProfileId,
        onSelectProfile = { profile ->
            applyProfileToEqualizer(eqState, profile)
        },
        onDeleteProfile = { profile, updatedPayload ->
            eqState.setCustomProfilesJson(encodeProfilesPayload(updatedPayload))
            if (eqState.selectedProfileId == "profile:${profile.id}") {
                eqState.setSelectedProfileId("manual")
            }
        },
        onDismiss = { showManageProfilesDialog = false },
    )

    if (showTempoPitchDialog) {
        TempoPitchDialog(onDismiss = { showTempoPitchDialog = false })
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.equalizer),
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                painter = painterResource(R.drawable.close),
                                contentDescription = null,
                            )
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                )

                EqualizerDialogContent(
                    eqEnabled = eqState.eqEnabled,
                    selectedProfileId = eqState.selectedProfileId,
                    currentProfileTitle = currentProfileTitle,
                    currentProfileSupportingText = currentProfileSupportingText,
                    activeDevice = activeDevice,
                    autoSwitchByDevice = eqState.autoSwitchByDevice,
                    assignedDeviceProfileTitle = assignedDeviceProfileTitle,
                    caps = caps,
                    bandCount = bandCount,
                    bandLevelsMb = bandLevelsMb,
                    minMb = minMb,
                    maxMb = maxMb,
                    outputGainEnabled = eqState.outputGainEnabled,
                    outputGainLocal = outputGainLocal,
                    volumeBoostLocal = volumeBoostLocal,
                    softLimiterEnabled = eqState.softLimiterEnabled,
                    spatialMode = eqState.spatialMode,
                    spatialStrengthLocal = spatialStrengthLocal,
                    reverbMixLocal = reverbMixLocal,
                    reverbRoomLocal = reverbRoomLocal,
                    bassBoostEnabled = eqState.bassBoostEnabled,
                    bassBoostStrengthLocal = bassBoostStrengthLocal,
                    virtualizerEnabled = eqState.virtualizerEnabled,
                    virtualizerStrengthLocal = virtualizerStrengthLocal,
                    onEnabledChange = {
                        eqState.setEqEnabled(it)
                        if (it && eqState.selectedProfileId.isBlank()) eqState.setSelectedProfileId("manual")
                    },
                    onOpenSystemEqualizer = openSystemEqualizer,
                    onApplyFlatPreset = {
                        if (playerConnection != null) {
                            playerConnection.service.applyEqFlatPreset()
                        } else {
                            eqState.setEqEnabled(true)
                            eqState.setBandLevelsRaw(encodeBandLevelsMb(List(bandCount) { 0 }))
                        }
                        eqState.setSelectedProfileId("flat")
                    },
                    onApplyBuiltInPreset = { index ->
                        if (playerConnection != null) {
                            playerConnection.service.applySystemEqPreset(index)
                        } else {
                            SoftwareEqDefaults.builtInPresets.getOrNull(index)?.let { preset ->
                                eqState.setEqEnabled(true)
                                eqState.setBandLevelsRaw(encodeBandLevelsMb(preset.bandLevelsMb))
                            }
                        }
                        eqState.setSelectedProfileId("system:$index")
                    },
                    onShowAutoEq = { showAutoEqDialog = true },
                    onShowManageProfiles = { showManageProfilesDialog = true },
                    onShowSaveProfile = { showSaveProfileDialog = true },
                    onImportClick = { importFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onExportSystemEqClick = {
                        pendingExportProfileJson = encodeSystemEqPresetJson(bandLevelsMb)
                        val cleanName = currentProfileTitle.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "sudoic_eq" }
                        exportFileLauncher.launch("${cleanName}_systemeq.json")
                    },
                    onAutoSwitchByDeviceChange = { eqState.setAutoSwitchByDevice(it) },
                    onAssignCurrentToDevice = {
                        val targetId =
                            if (eqState.selectedProfileId == "flat" ||
                                eqState.selectedProfileId.startsWith("system:") ||
                                eqState.selectedProfileId.startsWith("profile:")
                            ) {
                                eqState.selectedProfileId
                            } else {
                                // Save current manual curve automatically as a profile for this device
                                val deviceProfile =
                                    EqProfile(
                                        id = "device-${activeDevice.id.hashCode()}-${UUID.randomUUID().toString().take(6)}",
                                        name = "${activeDevice.name} EQ",
                                        bandCenterFreqHz = caps.centerFreqHz,
                                        bandLevelsMb = bandLevelsMb,
                                        outputGainMb = if (eqState.outputGainEnabled) eqState.outputGainMb else 0,
                                        bassBoostStrength = if (eqState.bassBoostEnabled) eqState.bassBoostStrength else 0,
                                        virtualizerStrength = if (eqState.virtualizerEnabled) eqState.virtualizerStrength else 0,
                                    )
                                val updatedPayload =
                                    EqProfilesPayload(
                                        profiles = (profiles + deviceProfile).sortedBy { it.name.lowercase() },
                                    )
                                eqState.setCustomProfilesJson(encodeProfilesPayload(updatedPayload))
                                val pid = "profile:${deviceProfile.id}"
                                eqState.setSelectedProfileId(pid)
                                pid
                            }
                        val updatedMap = deviceProfilesMap.toMutableMap().apply { put(activeDevice.id, targetId) }
                        eqState.setDeviceProfilesJson(encodeDeviceProfilesMap(updatedMap))
                        android.widget.Toast
                            .makeText(
                                context,
                                "Assigned EQ to ${activeDevice.name}",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                    },
                    onClearDeviceAssignment = {
                        val updatedMap = deviceProfilesMap.toMutableMap().apply { remove(activeDevice.id) }
                        eqState.setDeviceProfilesJson(encodeDeviceProfilesMap(updatedMap))
                        android.widget.Toast
                            .makeText(
                                context,
                                "Cleared Auto-EQ for ${activeDevice.name}",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                    },
                    onResetBands = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setBandLevelsRaw(encodeBandLevelsMb(List(bandCount) { 0 }))
                    },
                    onBandLevelsChange = { bandLevelsMb = it },
                    onBandLevelsChangeFinished = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setBandLevelsRaw(encodeBandLevelsMb(bandLevelsMb))
                    },
                    onOutputGainEnabledChange = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setOutputGainEnabled(it)
                    },
                    onOutputGainLocalChange = { outputGainLocal = it },
                    onOutputGainFinished = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setOutputGainMb(it)
                    },
                    onVolumeBoostLocalChange = { volumeBoostLocal = it },
                    onVolumeBoostFinished = { eqState.setVolumeBoostPercent(it) },
                    onSoftLimiterEnabledChange = { eqState.setSoftLimiterEnabled(it) },
                    onSpatialModeChange = { eqState.setSpatialMode(it) },
                    onSpatialStrengthLocalChange = { spatialStrengthLocal = it },
                    onSpatialStrengthFinished = { eqState.setSpatialStrength(it) },
                    onReverbMixLocalChange = { reverbMixLocal = it },
                    onReverbMixFinished = { eqState.setReverbMix(it) },
                    onReverbRoomLocalChange = { reverbRoomLocal = it },
                    onReverbRoomFinished = { eqState.setReverbRoomSize(it) },
                    onOpenSpeedVibes = { showTempoPitchDialog = true },
                    onBassBoostEnabledChange = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setBassBoostEnabled(it)
                    },
                    onBassBoostStrengthChange = { bassBoostStrengthLocal = it },
                    onBassBoostFinished = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setBassBoostStrength(it)
                    },
                    onVirtualizerEnabledChange = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setVirtualizerEnabled(it)
                    },
                    onVirtualizerStrengthChange = { virtualizerStrengthLocal = it },
                    onVirtualizerFinished = {
                        eqState.setSelectedProfileId("manual")
                        eqState.setVirtualizerStrength(it)
                    },
                )
            }
        }
    }
}
