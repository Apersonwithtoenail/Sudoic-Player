/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */
package moe.rukamori.archivetune.playback.audio

import moe.rukamori.archivetune.playback.EqCapabilities
import moe.rukamori.archivetune.playback.EqSettings
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.playback.PlaybackConstants
import moe.rukamori.archivetune.playback.SoftwareEqDefaults

import moe.rukamori.archivetune.playback.audio.AudioPolicyConstants

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.audiodsp.FALL
import moe.rukamori.archivetune.audiodsp.RISE
import timber.log.Timber
import kotlin.math.abs

internal inline fun <T> readAudioEffectValue(
    operation: String,
    block: () -> T,
): T? = runCatching(block).onFailure { error ->
    Timber.tag("MusicService").w(error, "Audio effect query failed: %s", operation)
}.getOrNull()

internal inline fun <T> MusicService.readAudioEffectValue(
    operation: String,
    block: () -> T,
): T? = moe.rukamori.archivetune.playback.audio.readAudioEffectValue(operation, block)

internal fun MusicService.updateEqCapabilitiesFromEffect(eq: Equalizer) {
    // Always expose the software 10-band DSP capabilities so Bluetooth/wired/speaker
    // playback has consistent 10-band ISO frequencies without OEM AudioEffect quirks.
    eqCapabilities.value = SoftwareEqDefaults.capabilities
}

internal fun MusicService.releaseAudioEffectInstances() {
    audioEffectsSessionId = null
    try { equalizer?.release() } catch (_: Exception) {}
    try { bassBoost?.release() } catch (_: Exception) {}
    try { virtualizer?.release() } catch (_: Exception) {}
    try { loudnessEnhancer?.release() } catch (_: Exception) {}
    equalizer = null
    bassBoost = null
    virtualizer = null
    loudnessEnhancer = null
    eqCapabilities.value = SoftwareEqDefaults.capabilities
}

internal fun MusicService.releaseAudioEffects() {
    audioEffectsInitializationJob?.cancel()
    audioEffectsInitializationJob = null
    releaseAudioEffectInstances()
}

internal fun MusicService.ensureAudioEffects(sessionId: Int) {
    if (sessionId <= 0) return
    if (audioEffectsSessionId == sessionId && (bassBoost != null || virtualizer != null)) return
    audioEffectsInitializationJob?.cancel()
    audioEffectsInitializationJob = null
    if (initializeAudioEffects(sessionId)) return
    audioEffectsInitializationJob = scope.launch {
        repeat(AudioPolicyConstants.AUDIO_EFFECT_INITIALIZATION_MAX_ATTEMPTS - 1) {
            delay(AudioPolicyConstants.AUDIO_EFFECT_INITIALIZATION_RETRY_DELAY_MS)
            if (localPlayer.audioSessionId != sessionId || !shouldKeepAudioEffectSessionOpen()) return@launch
            if (initializeAudioEffects(sessionId)) return@launch
        }
    }
}

internal fun MusicService.initializeAudioEffects(sessionId: Int): Boolean {
    releaseAudioEffectInstances()
    audioEffectsSessionId = sessionId
    // Software TenBandEqAudioProcessor handles 10-band EQ, preamp, volume boost, and soft limiting.
    // Do NOT attach platform BassBoost/Virtualizer unless the user explicitly enables them,
    // as OEM MediaTek audiofx drivers can introduce static and muffled audio on idle sessions.
    eqCapabilities.value = SoftwareEqDefaults.capabilities
    applyEqSettingsToEffects(desiredEqSettings.value)
    return eqProcessorByPlayer.isNotEmpty() || bassBoost != null || virtualizer != null
}

internal inline fun <T> MusicService.createAudioEffect(
    name: String,
    sessionId: Int,
    factory: () -> T,
): T? = runCatching(factory).onFailure { error ->
    Timber.tag(PlaybackConstants.TAG).w(error, "%s initialization failed for audio session %d", name, sessionId)
}.getOrNull()

internal fun MusicService.applyEqSettingsToEffects(settings: EqSettings) {
    val runAdaptiveLoudness =
        audioNormalizationEnabled &&
            settings.adaptiveLoudnessEnabled &&
            !currentTrackHasLoudnessMetadata
    // 1. Update every active ExoPlayer's software 10-band DSP processor (primary + crossfade decks).
    for (processor in eqProcessorByPlayer.values) {
        processor.updateSettings(
            eqEnabled = settings.enabled,
            bandLevelsMb = settings.bandLevelsMb,
            preampEnabled = settings.outputGainEnabled,
            preampMb = settings.outputGainMb,
            volumeBoostPercent = settings.volumeBoostPercent,
            softLimiterEnabled = settings.softLimiterEnabled,
            spatialMode = settings.spatialMode,
            spatialStrength = settings.spatialStrength,
            reverbMixPercent = settings.reverbMixPercent,
            reverbRoomSizePercent = settings.reverbRoomSizePercent,
            adaptiveLoudnessEnabled = runAdaptiveLoudness,
            targetLufs = settings.targetLufs.toDouble(),
        )
    }

    // Ensure hardware audio offload is disabled while software DSP is active so PCM frames
    // flow through TenBandEqAudioProcessor.
    if (settings.requiresSoftwareDsp() && isPlayerInitialized()) {
        playerEngineHolder.updateAudioOffload(enabled = false, crossfadeEnabled = crossfadeEnabled)
    }

    // Ensure legacy OEM Equalizer / LoudnessEnhancer never double-apply if present.
    equalizer?.let { eq -> runCatching { eq.enabled = false } }
    loudnessEnhancer?.let { le -> runCatching { le.enabled = false } }

    // 2. Lazily attach optional platform BassBoost & Virtualizer ONLY when explicitly enabled.
    val sessionId = audioEffectsSessionId ?: 0
    if (settings.bassBoostEnabled && sessionId > 0) {
        if (bassBoost == null) {
            bassBoost = createAudioEffect("BassBoost", sessionId) { BassBoost(0, sessionId) }
        }
        bassBoost?.let { bb ->
            runCatching { bb.enabled = true }
            runCatching { bb.setStrength(settings.bassBoostStrength.toShort()) }
        }
    } else {
        bassBoost?.let { bb ->
            runCatching { bb.enabled = false }
            runCatching { bb.release() }
        }
        bassBoost = null
    }

    if (settings.virtualizerEnabled && sessionId > 0) {
        if (virtualizer == null) {
            virtualizer = createAudioEffect("Virtualizer", sessionId) { Virtualizer(0, sessionId) }
        }
        virtualizer?.let { v ->
            runCatching { v.enabled = true }
            runCatching { v.setStrength(settings.virtualizerStrength.toShort()) }
        }
    } else {
        virtualizer?.let { v ->
            runCatching { v.enabled = false }
            runCatching { v.release() }
        }
        virtualizer = null
    }
}

internal fun MusicService.shouldKeepAudioEffectSessionOpen(): Boolean {
    val playbackState = localPlayer.playbackState
    return playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY
}

internal fun MusicService.reconcileAudioEffectSession() {
    if (!shouldKeepAudioEffectSessionOpen()) {
        closeAudioEffectSession()
        return
    }
    val sessionId = localPlayer.audioSessionId
    if (sessionId > 0) rebindAudioEffectSession(sessionId)
}

internal fun MusicService.openAudioEffectSession() {
    if (isAudioEffectSessionOpened) return
    val sessionId = localPlayer.audioSessionId
    if (sessionId <= 0) return
    isAudioEffectSessionOpened = true
    openedAudioSessionId = sessionId
    ensureAudioEffects(sessionId)
    sendOpenAudioEffectSessionBroadcast(sessionId)
}

internal fun MusicService.closeAudioEffectSession() {
    if (!isAudioEffectSessionOpened) return
    isAudioEffectSessionOpened = false
    val sessionId = openedAudioSessionId ?: localPlayer.audioSessionId
    openedAudioSessionId = null
    releaseAudioEffects()
    if (sessionId <= 0) return
    sendCloseAudioEffectSessionBroadcast(sessionId)
}

internal fun MusicService.rebindAudioEffectSession(newSessionId: Int) {
    if (newSessionId <= 0 || !shouldKeepAudioEffectSessionOpen()) return
    val oldSessionId = openedAudioSessionId
    if (!isAudioEffectSessionOpened) {
        openAudioEffectSession()
        return
    }
    if (oldSessionId == newSessionId) {
        ensureAudioEffects(newSessionId)
        return
    }
    if (oldSessionId != null && oldSessionId > 0) sendCloseAudioEffectSessionBroadcast(oldSessionId)
    openedAudioSessionId = newSessionId
    ensureAudioEffects(newSessionId)
    sendOpenAudioEffectSessionBroadcast(newSessionId)
}

internal fun MusicService.sendOpenAudioEffectSessionBroadcast(sessionId: Int) {
    sendBroadcast(
        android.content.Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        },
    )
}

internal fun MusicService.sendCloseAudioEffectSessionBroadcast(sessionId: Int) {
    sendBroadcast(
        android.content.Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
        },
    )
}

internal fun MusicService.currentEffectivePlayerVolume(): Float = calculateEffectivePlayerVolume(playerVolume.value, normalizeFactor.value, audioFocusVolumeFactor.value)

internal fun MusicService.currentEffectivePlayerVolumeForMediaId(mediaId: String): Float {
    val targetNormalizeFactor = if (audioNormalizationEnabled) audioNormalizationFactorCache[mediaId] ?: 1f else 1f
    return calculateEffectivePlayerVolume(playerVolume.value, targetNormalizeFactor, audioFocusVolumeFactor.value)
}

internal fun MusicService.updateEffectiveVolume(finalVolume: Float) {
    if (!isPlayerInitialized() || !shouldRampEffectiveVolume(finalVolume)) {
        applyEffectiveVolumeImmediately(finalVolume)
        return
    }
    val startVolume = player.volume.takeIf { it.isFinite() }?.coerceIn(0f, maxSafeGainFactor) ?: finalVolume
    val targetVolume = finalVolume.coerceIn(0f, maxSafeGainFactor)
    if (abs(targetVolume - startVolume) <= AudioPolicyConstants.EFFECTIVE_VOLUME_RAMP_MIN_DELTA) {
        applyEffectiveVolumeImmediately(targetVolume)
        return
    }
    effectiveVolumeRampJob?.cancel()
    effectiveVolumeRampJob = scope.launch {
        val durationMs = if (targetVolume > startVolume) AudioPolicyConstants.EFFECTIVE_VOLUME_RAMP_UP_MS else AudioPolicyConstants.EFFECTIVE_VOLUME_RAMP_DOWN_MS
        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        while (isActive) {
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAtMs
            val progress = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val easedProgress = progress * progress * (3f - (2f * progress))
            val interpolatedVolume = startVolume + ((targetVolume - startVolume) * easedProgress)
            renderEffectiveVolume(interpolatedVolume)
            if (progress >= 1f) break
            delay(AudioPolicyConstants.EFFECTIVE_VOLUME_RAMP_FRAME_MS)
        }
        renderEffectiveVolume(targetVolume)
        effectiveVolumeRampJob = null
    }
}

internal fun MusicService.shouldRampEffectiveVolume(finalVolume: Float): Boolean {
    if (isCrossfading || crossfadeHandoffInProgress) return false
    if (!shouldKeepPlaybackAudible()) return false
    if (!finalVolume.isFinite()) return false
    if (player.volume <= AudioPolicyConstants.STUCK_MUTED_VOLUME_EPSILON) return false
    return true
}

internal fun MusicService.applyEffectiveVolumeImmediately(finalVolume: Float = currentEffectivePlayerVolume()) {
    effectiveVolumeRampJob?.cancel()
    effectiveVolumeRampJob = null
    renderEffectiveVolume(finalVolume)
}

internal fun MusicService.renderEffectiveVolume(finalVolume: Float = currentEffectivePlayerVolume()) {
    crossfadeBaseVolume = finalVolume
    val incomingPlayer = secondaryCrossfadePlayer
    if (isCrossfading && incomingPlayer != null) {
        val incomingBaseVolume = secondaryCrossfadeTarget?.let { currentEffectivePlayerVolumeForMediaId(it.mediaId) } ?: finalVolume
        crossfadeIncomingBaseVolume = incomingBaseVolume
        applyCrossfadeVolumes(crossfadeProgress, finalVolume, incomingBaseVolume, localPlayer, incomingPlayer)
        return
    }
    if (isPlayerInitialized()) player.volume = finalVolume
    incomingPlayer?.volume = 0f
}

internal fun MusicService.applyCrossfadeVolumes(progress: Float, outgoingBaseVolume: Float, incomingBaseVolume: Float, outgoingPlayer: ExoPlayer, incomingPlayer: ExoPlayer) {
    outgoingPlayer.volume = (outgoingBaseVolume * FALL(progress)).coerceIn(0f, maxSafeGainFactor)
    incomingPlayer.volume = (incomingBaseVolume * RISE(progress)).coerceIn(0f, maxSafeGainFactor)
}
