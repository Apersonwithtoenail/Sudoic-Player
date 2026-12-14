/*
 * Sudoic (2026) | Ported from InterTune (Copyright (C) 2026 InterTune)
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.player_0.living

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.audiodsp.AudioLevelMeter
import kotlin.math.max
import kotlin.math.min

/**
 * InterTune's Living Blur player background:
 * reduces album art to breathing color patches/ribbons drawn at 1/8th scale & stretched
 * with hardware blur, capped at 30fps, pulsing smoothly to live audio Bass/Mid/High levels.
 */
@Composable
fun LivingBackground(
    cover: Any?,
    playing: Boolean,
    onScreen: Boolean,
    strength: Float = 0.55f,
    smoothing: Float = 0.5f,
    colours: LivingColours = LivingColours.COVER,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    covered: Boolean = false,
) {
    BoxWithConstraints(modifier) {
        LivingPicture(
            cover = cover,
            playing = playing,
            onScreen = onScreen,
            covered = covered,
            strength = strength,
            smoothing = smoothing,
            colours = colours,
            alpha = alpha,
            wide = constraints.maxWidth,
            tall = constraints.maxHeight,
        )
    }
}

@Composable
private fun LivingPicture(
    cover: Any?,
    playing: Boolean,
    onScreen: Boolean,
    covered: Boolean,
    strength: Float,
    smoothing: Float,
    colours: LivingColours,
    alpha: Float,
    wide: Int,
    tall: Int,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val look = remember { LivingLook() }
    val stretch = remember { mutableStateOf(Offset(1f, 1f)) }

    val upright = tall >= wide
    val ribbons = colours == LivingColours.MAIN
    val across = if (ribbons) LivingField.FLOW_ACROSS else LivingField.ACROSS
    val along = LivingField.along(
        long = max(wide, tall).toFloat(),
        short = min(wide, tall).toFloat(),
        across = across,
        most = if (ribbons) LivingField.FLOW_MOST_ALONG else LivingField.MOST_ALONG,
    )
    val motion = remember(upright, along, across) {
        if (upright) LivingMotion(across, along) else LivingMotion(along, across)
    }

    motion.strength = strength
    motion.smoothing = smoothing
    motion.separate = ribbons

    val still = LocalAnimationsDisabled.current

    var frame by remember { mutableLongStateOf(0L) }
    var covers by remember { mutableIntStateOf(0) }

    LaunchedEffect(cover, motion, colours) {
        if (cover == null) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                context.imageLoader.execute(
                    ImageRequest.Builder(context)
                        .data(cover)
                        .size(128, 128)
                        .allowHardware(false)
                        .build(),
                ).image?.toBitmap()
            }.getOrNull() ?: return@withContext null

            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return@withContext null
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            when (colours) {
                LivingColours.MAIN -> LivingField.mainColours(pixels, w, h).let { three ->
                    IntArray(motion.count) { three[MusicLevels.BASS] } to three
                }
                LivingColours.COVER -> LivingField.patches(pixels, w, h, motion.columns, motion.rows) to null
            }
        } ?: return@LaunchedEffect
        val (patches, mains) = result
        motion.turnTo(patches, glow = mains?.get(MusicLevels.BASS), mains = mains)
        covers++
    }

    LaunchedEffect(onScreen, covered, playing, covers, motion, lifecycleOwner, still) {
        if (!onScreen || covered) {
            look.unseen = true
            return@LaunchedEffect
        }
        if (still) {
            motion.settle()
            frame++
            return@LaunchedEffect
        }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (look.unseen) {
                look.unseen = false
                motion.arrive(hold = true)
            }
            try {
                val levels = FloatArray(MusicLevels.VALUES)
                val heard = LivingMotion.Heard { _ ->
                    levels.takeIf { playing && AudioLevelMeter.readInto(it) }
                }
                while (playing || !motion.atRest()) {
                    withFrameNanos { now ->
                        if (motion.frame(now, livingRedraws, playing, heard)) {
                            frame = now
                        }
                    }
                }
                frame++
            } finally {
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    look.unseen = true
                }
            }
        }
    }

    LaunchedEffect(onScreen, still, lifecycleOwner) {
        if (!onScreen || still) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            AudioLevelMeter.watch()
            try {
                awaitCancellation()
            } finally {
                AudioLevelMeter.unwatch()
            }
        }
    }

    Canvas(Modifier.fillMaxSize().drawnSmall(stretch, alpha)) {
        @Suppress("UNUSED_VARIABLE")
        val redrawnAt = frame
        drawIntoCanvas { canvas ->
            look.discs.field(canvas.nativeCanvas, motion, size.width, size.height)
        }
    }
}

private val livingRedraws = RedrawPace()

private class LivingLook {
    var unseen = false
    val discs = LivingDiscs()
}

internal class LivingDiscs {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val into = RectF()

    private val soft: Bitmap = run {
        val side = 64
        val alphas = IntArray(side * side) {
            val x = (it % side + 0.5f) / side * 2 - 1
            val y = (it / side + 0.5f) / side * 2 - 1
            val inside = max(0f, 1f - (x * x + y * y))
            ((inside * inside * 255).toInt() shl 24)
        }
        createBitmap(side, side, Bitmap.Config.ALPHA_8).apply {
            setPixels(alphas, 0, side, 0, 0, side, side)
        }
    }

    fun disc(
        canvas: android.graphics.Canvas,
        x: Float,
        y: Float,
        halfWidth: Float,
        halfHeight: Float,
        color: Int,
        strength: Float,
    ) {
        paint.color = color
        paint.alpha = (strength.coerceIn(0f, 1f) * 255).toInt()
        into.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
        canvas.drawBitmap(soft, null, into, paint)
    }

    fun field(canvas: android.graphics.Canvas, motion: LivingMotion, width: Float, height: Float) {
        canvas.drawColor(motion.under)
        val cellWidth = width / motion.columns
        val cellHeight = height / motion.rows
        for (i in 0 until motion.count) {
            val radius = motion.radius(i)
            disc(
                canvas,
                motion.x(i) * width,
                motion.y(i) * height,
                radius * cellWidth,
                radius * cellHeight,
                motion.color(i),
                1f,
            )
        }
        disc(canvas, width / 2, height, width * 0.8f, height * motion.glowHeight(), motion.glow, motion.glowStrength())
        disc(canvas, width / 2, 0f, width * 0.8f, height * motion.glowHeight() * 0.7f, motion.glow, motion.glowStrength() * 0.8f)
    }
}

internal const val LIVING_SHRINK = 8
private const val LIVING_SMOOTHING = 2.5f

internal fun Modifier.drawnSmall(stretched: MutableState<Offset>, alpha: Float): Modifier = run {
    var stretch by stretched
    layout { measurable, constraints ->
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
            val placeable = measurable.measure(constraints)
            return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val small = measurable.measure(Constraints.fixed(max(1, width / LIVING_SHRINK), max(1, height / LIVING_SHRINK)))
        stretch = Offset(width / small.width.toFloat(), height / small.height.toFloat())
        layout(width, height) { small.place(0, 0) }
    }.graphicsLayer {
        scaleX = stretch.x
        scaleY = stretch.y
        transformOrigin = TransformOrigin(0f, 0f)
        compositingStrategy = CompositingStrategy.Offscreen
        this.alpha = alpha
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            renderEffect = BlurEffect(LIVING_SMOOTHING, LIVING_SMOOTHING, TileMode.Clamp)
        }
    }
}
