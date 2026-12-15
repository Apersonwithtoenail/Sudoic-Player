/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.menu.equalizer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor
import moe.rukamori.archivetune.playback.EqCapabilities

@Composable
internal fun EqualizerBandsSection(
    caps: EqCapabilities,
    bandCount: Int,
    bandLevelsMb: List<Int>,
    minMb: Int,
    maxMb: Int,
    onResetBands: () -> Unit,
    onBandLevelsChange: (List<Int>) -> Unit,
    onBandLevelsChangeFinished: () -> Unit,
) {
    EqSection(
        title = stringResource(R.string.eq_bands),
        trailing = {
            TextButton(
                onClick = onResetBands,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(R.string.reset))
            }
        },
    ) {
        caps.centerFreqHz.forEachIndexed { band, hz ->
            val label = formatHz(hz)
            val value = bandLevelsMb.getOrNull(band) ?: 0
            val valueDb = (value / 100f).coerceIn(-24f, 24f)

            EqBandSliderRow(
                label = label,
                value = value,
                valueLabel = formatDb(valueDb),
                minMb = minMb,
                maxMb = maxMb,
                onValueChange = { newValue ->
                    val coerced = newValue.toInt().coerceIn(minMb, maxMb)
                    val updated =
                        bandLevelsMb.toMutableList().apply {
                            while (size < bandCount) add(0)
                            set(band, coerced)
                        }
                    onBandLevelsChange(updated)
                },
                onValueChangeFinished = onBandLevelsChangeFinished,
            )

            if (band != caps.centerFreqHz.lastIndex) {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
internal fun EqualizerEffectsSections(
    outputGainEnabled: Boolean,
    outputGainLocal: Int,
    volumeBoostLocal: Int,
    softLimiterEnabled: Boolean,
    spatialMode: Int,
    spatialStrengthLocal: Int,
    reverbMixLocal: Int,
    reverbRoomLocal: Int,
    bassBoostEnabled: Boolean,
    bassBoostStrengthLocal: Int,
    virtualizerEnabled: Boolean,
    virtualizerStrengthLocal: Int,
    onOutputGainEnabledChange: (Boolean) -> Unit,
    onOutputGainLocalChange: (Int) -> Unit,
    onOutputGainFinished: (Int) -> Unit,
    onVolumeBoostLocalChange: (Int) -> Unit,
    onVolumeBoostFinished: (Int) -> Unit,
    onSoftLimiterEnabledChange: (Boolean) -> Unit,
    onSpatialModeChange: (Int) -> Unit,
    onSpatialStrengthLocalChange: (Int) -> Unit,
    onSpatialStrengthFinished: (Int) -> Unit,
    onReverbMixLocalChange: (Int) -> Unit,
    onReverbMixFinished: (Int) -> Unit,
    onReverbRoomLocalChange: (Int) -> Unit,
    onReverbRoomFinished: (Int) -> Unit,
    onOpenSpeedVibes: () -> Unit,
    onBassBoostEnabledChange: (Boolean) -> Unit,
    onBassBoostStrengthChange: (Int) -> Unit,
    onBassBoostFinished: (Int) -> Unit,
    onVirtualizerEnabledChange: (Boolean) -> Unit,
    onVirtualizerStrengthChange: (Int) -> Unit,
    onVirtualizerFinished: (Int) -> Unit,
) {
    val spatialModes =
        listOf(
            TenBandEqAudioProcessor.SPATIAL_MODE_OFF to "Off",
            TenBandEqAudioProcessor.SPATIAL_MODE_CROSSFEED to "Crossfeed",
            TenBandEqAudioProcessor.SPATIAL_MODE_WIDE to "Wide Stage",
            TenBandEqAudioProcessor.SPATIAL_MODE_BINAURAL to "Binaural",
        )
    val spatialSubtitle =
        when (spatialMode) {
            TenBandEqAudioProcessor.SPATIAL_MODE_CROSSFEED -> "BS2B natural headphone crossfeed (reduces ear fatigue)"
            TenBandEqAudioProcessor.SPATIAL_MODE_WIDE -> "Mid/Side stereo stage widener with tight mono bass"
            TenBandEqAudioProcessor.SPATIAL_MODE_BINAURAL -> "Studio binaural crossfeed with subtle room reflections"
            else -> "Software headphone crossfeed & spatial stage (works on any headphones)"
        }

    EqSection(
        title = "Spatial Audio & Crossfeed",
        subtitle = spatialSubtitle,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            spatialModes.forEach { (mode, label) ->
                FilterChip(
                    selected = spatialMode == mode,
                    onClick = { onSpatialModeChange(mode) },
                    label = { Text(text = label) },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    border = null,
                )
            }
        }

        if (spatialMode != TenBandEqAudioProcessor.SPATIAL_MODE_OFF) {
            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Slider(
                        value = spatialStrengthLocal.toFloat().coerceIn(0f, 100f),
                        onValueChange = { onSpatialStrengthLocalChange(it.toInt().coerceIn(0, 100)) },
                        onValueChangeFinished = { onSpatialStrengthFinished(spatialStrengthLocal) },
                        valueRange = 0f..100f,
                        colors =
                            SliderDefaults.colors(
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surface,
                            ),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = "$spatialStrengthLocal%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))

    EqSection(
        title = "Studio Reverb & Audio Vibes",
        subtitle = "Software Freeverb stereo hall + Slowed & Reverb / Nightcore presets",
        trailing = {
            TextButton(
                onClick = onOpenSpeedVibes,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text("Speed & Vibes")
            }
        },
    ) {
        Surface(
            color =
                if (reverbMixLocal > 0) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Mix",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.width(48.dp),
                    )
                    Slider(
                        value = reverbMixLocal.toFloat().coerceIn(0f, 100f),
                        onValueChange = { onReverbMixLocalChange(it.toInt().coerceIn(0, 100)) },
                        onValueChangeFinished = { onReverbMixFinished(reverbMixLocal) },
                        valueRange = 0f..100f,
                        colors =
                            SliderDefaults.colors(
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surface,
                            ),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = if (reverbMixLocal <= 0) "Off" else "$reverbMixLocal%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                if (reverbMixLocal > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Room",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.width(48.dp),
                        )
                        Slider(
                            value = reverbRoomLocal.toFloat().coerceIn(0f, 100f),
                            onValueChange = { onReverbRoomLocalChange(it.toInt().coerceIn(0, 100)) },
                            onValueChangeFinished = { onReverbRoomFinished(reverbRoomLocal) },
                            valueRange = 0f..100f,
                            colors =
                                SliderDefaults.colors(
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.surface,
                                ),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = "$reverbRoomLocal%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))

    EqSection(
        title = stringResource(R.string.eq_volume_boost),
        subtitle = stringResource(R.string.eq_volume_boost_desc),
    ) {
        val boostDb = TenBandEqAudioProcessor.volumeBoostPercentToDb(volumeBoostLocal).toFloat()
        Surface(
            color =
                if (volumeBoostLocal > TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Slider(
                    value =
                        volumeBoostLocal
                            .toFloat()
                            .coerceIn(
                                TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT.toFloat(),
                                TenBandEqAudioProcessor.MAX_VOLUME_BOOST_PERCENT.toFloat(),
                            ),
                    onValueChange = {
                        onVolumeBoostLocalChange(
                            it.toInt().coerceIn(
                                TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT,
                                TenBandEqAudioProcessor.MAX_VOLUME_BOOST_PERCENT,
                            ),
                        )
                    },
                    onValueChangeFinished = { onVolumeBoostFinished(volumeBoostLocal) },
                    valueRange =
                        TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT.toFloat()..
                            TenBandEqAudioProcessor.MAX_VOLUME_BOOST_PERCENT.toFloat(),
                    colors =
                        SliderDefaults.colors(
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surface,
                        ),
                    modifier = Modifier.weight(1f),
                )

                Spacer(Modifier.width(12.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                ) {
                    Text(
                        text =
                            if (volumeBoostLocal <= TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT) {
                                "100%"
                            } else {
                                "$volumeBoostLocal% (${formatDb(boostDb)})"
                            },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.eq_soft_limiter),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.eq_soft_limiter_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = softLimiterEnabled,
                    onCheckedChange = onSoftLimiterEnabledChange,
                    thumbContent = {
                        Icon(
                            painter = painterResource(id = if (softLimiterEnabled) R.drawable.check else R.drawable.close),
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    },
                )
            }
        }
    }

    Spacer(Modifier.height(16.dp))

    EqSection(
        title = stringResource(R.string.eq_output_gain),
        subtitle = stringResource(R.string.eq_output_gain_desc),
    ) {
        EqToggleSliderRow(
            enabled = outputGainEnabled,
            onEnabledChange = onOutputGainEnabledChange,
            value = outputGainLocal,
            onValueChange = onOutputGainLocalChange,
            valueRange = -1500..1500,
            formatValue = { formatDb(it / 100f) },
            onValueChangeFinished = { onOutputGainFinished(outputGainLocal) },
        )
    }

    Spacer(Modifier.height(16.dp))

    EqSection(title = stringResource(R.string.eq_bass_boost)) {
        EqToggleSliderRow(
            enabled = bassBoostEnabled,
            onEnabledChange = onBassBoostEnabledChange,
            value = bassBoostStrengthLocal,
            onValueChange = onBassBoostStrengthChange,
            valueRange = 0..1000,
            formatValue = { "${it / 10}%" },
            onValueChangeFinished = { onBassBoostFinished(bassBoostStrengthLocal) },
        )
    }

    Spacer(Modifier.height(16.dp))

    EqSection(title = stringResource(R.string.eq_virtualizer)) {
        EqToggleSliderRow(
            enabled = virtualizerEnabled,
            onEnabledChange = onVirtualizerEnabledChange,
            value = virtualizerStrengthLocal,
            onValueChange = onVirtualizerStrengthChange,
            valueRange = 0..1000,
            formatValue = { "${it / 10}%" },
            onValueChangeFinished = { onVirtualizerFinished(virtualizerStrengthLocal) },
        )
    }
}
