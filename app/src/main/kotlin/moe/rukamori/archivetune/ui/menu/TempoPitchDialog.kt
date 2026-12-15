/*
 * Sudoic (2026) | Tempo, Pitch & Slowed + Reverb Audio Vibes Dialog
 * SPDX-License-Identifier: GPL-3.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.menu

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.PlaybackParameters
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor
import moe.rukamori.archivetune.constants.EqualizerReverbMixKey
import moe.rukamori.archivetune.constants.EqualizerReverbRoomSizeKey
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.menu.tempo.PitchControls
import moe.rukamori.archivetune.ui.menu.tempo.PitchMax
import moe.rukamori.archivetune.ui.menu.tempo.PitchMin
import moe.rukamori.archivetune.ui.menu.tempo.PitchMode
import moe.rukamori.archivetune.ui.menu.tempo.TempoControls
import moe.rukamori.archivetune.ui.menu.tempo.TempoMax
import moe.rukamori.archivetune.ui.menu.tempo.TempoMin
import moe.rukamori.archivetune.ui.menu.tempo.isPitchSemitoneAligned
import moe.rukamori.archivetune.ui.menu.tempo.safeCoerceIn
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.abs

private data class AudioVibePreset(
    val name: String,
    val speed: Float,
    val pitch: Float,
    val reverbMix: Int,
    val reverbRoom: Int,
)

private val AUDIO_VIBE_PRESETS =
    listOf(
        AudioVibePreset("Normal", 1.0f, 1.0f, 0, 68),
        AudioVibePreset("Slowed + Reverb", 0.85f, 0.85f, 42, 74),
        AudioVibePreset("Deep Slowed", 0.78f, 0.78f, 54, 84),
        AudioVibePreset("Nightcore", 1.25f, 1.22f, 0, 68),
        AudioVibePreset("Sped Up", 1.18f, 1.0f, 0, 68),
        AudioVibePreset("Concert Hall", 1.0f, 1.0f, 34, 72),
    )

@Composable
fun TempoPitchDialog(onDismiss: () -> Unit) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val initialSpeed = remember { playerConnection.player.playbackParameters.speed }
    val initialPitch = remember { playerConnection.player.playbackParameters.pitch }

    val (savedReverbMix, setSavedReverbMix) =
        rememberPreference(EqualizerReverbMixKey, defaultValue = TenBandEqAudioProcessor.DEFAULT_REVERB_MIX)
    val (savedReverbRoom, setSavedReverbRoom) =
        rememberPreference(EqualizerReverbRoomSizeKey, defaultValue = TenBandEqAudioProcessor.DEFAULT_REVERB_ROOM_SIZE)

    var tempo by remember {
        mutableFloatStateOf(initialSpeed.safeCoerceIn(TempoMin, TempoMax, fallback = 1f))
    }

    var pitch by remember {
        mutableFloatStateOf(initialPitch.safeCoerceIn(PitchMin, PitchMax, fallback = 1f))
    }

    var reverbMix by remember { mutableIntStateOf(savedReverbMix.coerceIn(0, 100)) }
    LaunchedEffect(savedReverbMix) { reverbMix = savedReverbMix.coerceIn(0, 100) }

    var reverbRoom by remember { mutableIntStateOf(savedReverbRoom.coerceIn(0, 100)) }
    LaunchedEffect(savedReverbRoom) { reverbRoom = savedReverbRoom.coerceIn(0, 100) }

    var pitchMode by rememberSaveable {
        mutableStateOf(
            if (isPitchSemitoneAligned(pitch)) PitchMode.Semitones else PitchMode.Multiplier,
        )
    }

    val applyPlaybackParameters: (Float, Float) -> Unit =
        remember(playerConnection) {
            { speed, pitchMultiplier ->
                playerConnection.player.playbackParameters =
                    PlaybackParameters(
                        speed.coerceIn(TempoMin, TempoMax),
                        pitchMultiplier.coerceIn(PitchMin, PitchMax),
                    )
            }
        }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(stringResource(R.string.tempo_and_pitch))
                Text(
                    text = "Speed, Pitch & Slowed + Reverb DSP",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    tempo = 1f
                    pitch = 1f
                    reverbMix = 0
                    reverbRoom = TenBandEqAudioProcessor.DEFAULT_REVERB_ROOM_SIZE
                    applyPlaybackParameters(tempo, pitch)
                    setSavedReverbMix(0)
                    setSavedReverbRoom(TenBandEqAudioProcessor.DEFAULT_REVERB_ROOM_SIZE)
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.reset))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                // 1-tap Audio Vibe Presets (Slowed + Reverb, Nightcore, Deep Slowed, Concert Hall)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Audio Vibes",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AUDIO_VIBE_PRESETS.forEach { preset ->
                            val isSelected =
                                abs(tempo - preset.speed) < 0.02f &&
                                    abs(pitch - preset.pitch) < 0.02f &&
                                    abs(reverbMix - preset.reverbMix) <= 3
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    tempo = preset.speed
                                    pitch = preset.pitch
                                    reverbMix = preset.reverbMix
                                    reverbRoom = preset.reverbRoom
                                    applyPlaybackParameters(preset.speed, preset.pitch)
                                    setSavedReverbMix(preset.reverbMix)
                                    setSavedReverbRoom(preset.reverbRoom)
                                },
                                label = { Text(preset.name) },
                                colors =
                                    FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                border = null,
                            )
                        }
                    }
                }

                HorizontalDivider()

                TempoControls(
                    tempo = tempo,
                    pitch = pitch,
                    onTempoChange = { tempo = it },
                    applyPlaybackParameters = applyPlaybackParameters,
                )

                HorizontalDivider()

                PitchControls(
                    pitch = pitch,
                    tempo = tempo,
                    pitchMode = pitchMode,
                    onPitchModeChange = { pitchMode = it },
                    onPitchChange = { pitch = it },
                    applyPlaybackParameters = applyPlaybackParameters,
                )

                HorizontalDivider()

                // Studio Reverb DSP Controls
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Studio Reverb",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (reverbMix <= 0) "Off" else "$reverbMix%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = reverbMix.toFloat(),
                        onValueChange = { reverbMix = it.toInt().coerceIn(0, 100) },
                        onValueChangeFinished = { setSavedReverbMix(reverbMix) },
                        valueRange = 0f..100f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (reverbMix > 0) {
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Room Size",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "$reverbRoom%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Slider(
                            value = reverbRoom.toFloat(),
                            onValueChange = { reverbRoom = it.toInt().coerceIn(0, 100) },
                            onValueChangeFinished = { setSavedReverbRoom(reverbRoom) },
                            valueRange = 0f..100f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
    )
}
