/*
 * Sudoic (2026) | Audio-reactive 3-band level meter for Living Blur
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.audiodsp

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lock-free, zero-allocation 3-band audio energy tap (Bass / Mid / High) feeding Living Blur.
 * When no UI watcher is active ([isWatched] == false), [analyzePcm] returns immediately at zero cost.
 */
object AudioLevelMeter {
    private val watchers = AtomicInteger(0)

    @Volatile
    var bass: Float = 0f
        private set

    @Volatile
    var mid: Float = 0f
        private set

    @Volatile
    var high: Float = 0f
        private set

    @Volatile
    var lastUpdatedNanos: Long = 0L
        private set

    val isWatched: Boolean
        get() = watchers.get() > 0

    fun watch() {
        watchers.incrementAndGet()
    }

    fun unwatch() {
        val next = watchers.decrementAndGet()
        if (next <= 0) {
            watchers.set(0)
            bass = 0f
            mid = 0f
            high = 0f
        }
    }

    // Filter state (only accessed sequentially on ExoPlayer's audio thread)
    private var lastSampleRate = 0
    private var lpBassCoeff = 0.0
    private var lpMidCoeff = 0.0
    private var lpBass = 0.0
    private var lpMid = 0.0

    fun reset() {
        lpBass = 0.0
        lpMid = 0.0
        bass = 0f
        mid = 0f
        high = 0f
    }

    fun analyzePcm(
        buffer: ByteBuffer,
        channelCount: Int,
        sampleRate: Int,
        isFloat: Boolean,
    ) {
        if (!isWatched || channelCount < 1 || sampleRate <= 0) return

        val pos = buffer.position()
        val limit = buffer.limit()
        val bytesPerSample = if (isFloat) 4 else 2
        val frameSize = bytesPerSample * channelCount
        val frames = (limit - pos) / frameSize
        if (frames <= 0) return

        if (sampleRate != lastSampleRate) {
            lastSampleRate = sampleRate
            // Decimated effective rate (~sampleRate / 4)
            val effRate = (sampleRate / 4.0).coerceAtLeast(4000.0)
            lpBassCoeff = exp(-2.0 * PI * 210.0 / effRate)
            lpMidCoeff = exp(-2.0 * PI * 2200.0 / effRate)
            lpBass = 0.0
            lpMid = 0.0
        }

        val step = 4
        var sumBassSq = 0.0
        var sumMidSq = 0.0
        var sumHighSq = 0.0
        var count = 0

        var f = 0
        while (f < frames) {
            val offset = pos + f * frameSize
            val sample =
                if (isFloat) {
                    val s0 = buffer.getFloat(offset).toDouble()
                    if (channelCount >= 2) 0.5 * (s0 + buffer.getFloat(offset + 4).toDouble()) else s0
                } else {
                    val s0 = buffer.getShort(offset).toDouble() / 32768.0
                    if (channelCount >= 2) 0.5 * (s0 + buffer.getShort(offset + 2).toDouble() / 32768.0) else s0
                }

            lpBass = lpBassCoeff * lpBass + (1.0 - lpBassCoeff) * sample
            lpMid = lpMidCoeff * lpMid + (1.0 - lpMidCoeff) * sample
            val b = lpBass
            val m = lpMid - lpBass
            val h = sample - lpMid

            sumBassSq += b * b
            sumMidSq += m * m
            sumHighSq += h * h
            count++
            f += step
        }

        if (count <= 0) return
        val inv = 1.0 / count.toDouble()
        val rmsBass = sqrt(sumBassSq * inv).toFloat()
        val rmsMid = sqrt(sumMidSq * inv).toFloat()
        val rmsHigh = sqrt(sumHighSq * inv).toFloat()

        // Map musical RMS into a punchy 0..1 visual range
        val targetBass = min(1f, rmsBass * 3.2f)
        val targetMid = min(1f, rmsMid * 3.8f)
        val targetHigh = min(1f, rmsHigh * 4.6f)

        bass = bass * 0.45f + targetBass * 0.55f
        mid = mid * 0.45f + targetMid * 0.55f
        high = high * 0.45f + targetHigh * 0.55f
        lastUpdatedNanos = System.nanoTime()
    }

    fun readInto(out: FloatArray): Boolean {
        if (!isWatched) return false
        val ageNanos = System.nanoTime() - lastUpdatedNanos
        if (ageNanos > 600_000_000L) return false
        val b = bass.coerceIn(0f, 1f)
        val m = mid.coerceIn(0f, 1f)
        val h = high.coerceIn(0f, 1f)
        val presence = (if (abs(b) + abs(m) + abs(h) > 0.015f) 1f else 0f)
        if (out.size >= 7) {
            out[0] = b
            out[1] = m
            out[2] = h
            out[3] = presence
            out[4] = (m * 0.7f + h * 0.3f).coerceIn(0f, 1f) // tension
            out[5] = (b * 1.15f).coerceIn(0f, 1f) // drop
            out[6] = ((b + m) * 0.55f).coerceIn(0f, 1f) // drive
        }
        return true
    }
}
