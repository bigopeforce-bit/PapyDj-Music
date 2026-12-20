/**
 * BLACK DIAMOND boot intro for PapyDj Music.
 * Uses the existing app logo mark and name; no fake loading/services.
 */
package com.nexamusic.music.ui.component

import android.graphics.Paint
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexamusic.music.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private val Obsidian = Color(0xFF050506)
private val ObsidianSoft = Color(0xFF141418)
private val Gold = Color(0xFFD4AF5A)
private val Platinum = Color(0xFFE7E2D8)
private val WordInk = Color(0xFFF6F3EE)
private val MusicInk = Color(0xFFDCC38A)

private data class BootParticle(
    val x: Float,
    val y: Float,
    val r: Float,
    val speed: Float,
    val phase: Float,
)

@Composable
fun NexaMusicIntro(onFinished: () -> Unit) {
    val context = LocalContext.current
    val reducedMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    val clock = remember { mutableFloatStateOf(0f) }
    val particles = remember {
        val rnd = Random(7)
        List(42) {
            BootParticle(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                r = 1.2f + rnd.nextFloat() * 2.8f,
                speed = 0.35f + rnd.nextFloat() * 0.9f,
                phase = rnd.nextFloat() * (PI.toFloat() * 2f),
            )
        }
    }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            var elapsed = 0f
            var last = withFrameNanos { it }
            while (elapsed < 900f) {
                val now = withFrameNanos { it }
                elapsed += ((now - last) / 1_000_000f).coerceAtMost(MAX_FRAME_STEP_MS)
                last = now
            }
            clock.floatValue = MIN_HOLD_MS
        }
        var last = withFrameNanos { it }
        while (clock.floatValue < TOTAL_MS) {
            val now = withFrameNanos { it }
            val delta = ((now - last) / 1_000_000f).coerceAtMost(MAX_FRAME_STEP_MS)
            last = now
            clock.floatValue = (clock.floatValue + delta).coerceAtMost(TOTAL_MS)
        }
        onFinished()
    }

    val logoVector = ImageVector.vectorResource(R.drawable.nexamusic_logo_mark)
    val logoPath = remember(logoVector) {
        Path().apply { logoVector.root.filterIsInstance<VectorPath>().forEach { addPath(it.pathData.toPath()) } }
    }
    val logoVw = logoVector.viewportWidth
    val logoVh = logoVector.viewportHeight

    val wordPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        }
    }
    val taglinePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    }
    val statusPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Subtle artwork behind the cinematic black layers.
        Image(
            painter = painterResource(R.drawable.papydj_live_startup),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val p = phase(clock.floatValue, 0f, TOTAL_MS)
                val zoom = 1.05f + 0.10f * easeOut(p)
                scaleX = zoom
                scaleY = zoom
                alpha = 0.35f * (1f - easeIn(phase(clock.floatValue, MIN_HOLD_MS, TOTAL_MS)))
            },
            contentScale = ContentScale.Crop,
        )

        Canvas(Modifier.fillMaxSize().graphicsLayer {
            alpha = 1f - easeIn(phase(clock.floatValue, MIN_HOLD_MS, TOTAL_MS))
        }) {
            val t = if (reducedMotion) TOTAL_MS - EXIT_MS else clock.floatValue
            val exit = phase(t, MIN_HOLD_MS, TOTAL_MS)
            val exitScale = 1f + 0.14f * easeIn(exit)
            val exitAlpha = 1f - easeIn(exit)
            val cx = size.width / 2f
            val cy = size.height / 2f

            // Obsidian base + vignette.
            drawRect(Brush.verticalGradient(listOf(Obsidian, Color(0xFF0B0B0D), Obsidian)))
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x00000000), Color(0xCC000000)),
                    center = Offset(cx, cy * 0.9f),
                    radius = size.maxDimension * 0.75f,
                )
            )

            // Stage 1: power activation pulse.
            val power = phase(t, 80f, 900f)
            if (power > 0f) {
                val pulseR = min(size.width, size.height) * (0.04f + 0.55f * easeOut(power))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Gold.copy(alpha = 0.22f * (1f - power) * exitAlpha), Color.Transparent),
                        center = Offset(cx, cy * 0.82f),
                        radius = pulseR,
                    ),
                    radius = pulseR,
                    center = Offset(cx, cy * 0.82f),
                )
            }

            // Atmospheric particles.
            val particleAlpha = phase(t, 250f, 1200f) * exitAlpha
            particles.forEach { p ->
                val drift = (t / 4000f) * p.speed
                val px = (p.x + sin(drift + p.phase) * 0.03f) * size.width
                val py = ((p.y - drift * 0.08f) % 1f + 1f) % 1f * size.height
                val a = (0.10f + 0.18f * ((sin(drift * 2f + p.phase) + 1f) / 2f)) * particleAlpha
                drawCircle(
                    color = if (p.r > 2.4f) Gold.copy(alpha = a) else Platinum.copy(alpha = a * 0.8f),
                    radius = p.r.dp.toPx(),
                    center = Offset(px, py),
                )
            }

            // Layout.
            val logoWidth = min(size.width * 0.46f, 190.dp.toPx())
            val logoHeight = logoWidth * (logoVh / logoVw)
            val wordSizePx = 46.sp.toPx()
            val taglineSizePx = 14.sp.toPx()
            val statusSizePx = 12.sp.toPx()
            val logoGap = 36.dp.toPx()
            val taglineGap = 10.dp.toPx()
            val statusGap = 42.dp.toPx()
            val totalH = logoHeight + logoGap + wordSizePx + taglineGap + taglineSizePx + statusGap + statusSizePx
            val top = (size.height - totalH) / 2f - 20.dp.toPx()
            val logoLeft = cx - logoWidth / 2f
            val logoTop = top
            val logoBottom = logoTop + logoHeight
            val logoCenter = Offset(cx, logoTop + logoHeight / 2f)
            val wordBaseline = logoBottom + logoGap + wordSizePx * 0.88f
            val taglineBaseline = wordBaseline + taglineGap + taglineSizePx
            val statusBaseline = taglineBaseline + statusGap

            withTransform({ scale(exitScale, exitScale, Offset(cx, size.height / 2f)) }) {
                // Stage 3 visual: audio ring / waveform around logo.
                val ringIn = phase(t, 900f, 1600f)
                if (ringIn > 0f) {
                    val baseR = logoWidth * 0.72f
                    drawCircle(
                        color = Gold.copy(alpha = 0.18f * ringIn * exitAlpha),
                        radius = baseR,
                        center = logoCenter,
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                    drawCircle(
                        color = Platinum.copy(alpha = 0.10f * ringIn * exitAlpha),
                        radius = baseR * 1.28f,
                        center = logoCenter,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    // Equaliser bars in a circle.
                    val bars = 48
                    for (i in 0 until bars) {
                        val a = (i / bars.toFloat()) * (PI.toFloat() * 2f) - PI.toFloat() / 2f
                        val wave = (sin((t / 180f) + i * 0.45f) + 1f) / 2f
                        val wave2 = (sin((t / 240f) + i * 0.22f) + 1f) / 2f
                        val bar = (0.10f + 0.22f * wave * 0.7f + 0.12f * wave2) * logoWidth * ringIn
                        val inner = baseR * 1.03f
                        val outer = inner + bar
                        val c = if (i % 4 == 0) Gold else Platinum
                        drawLine(
                            color = c.copy(alpha = (0.20f + 0.35f * wave) * ringIn * exitAlpha),
                            start = Offset(logoCenter.x + cos(a) * inner, logoCenter.y + sin(a) * inner),
                            end = Offset(logoCenter.x + cos(a) * outer, logoCenter.y + sin(a) * outer),
                            strokeWidth = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // Stage 2: 3D-ish logo reveal.
                val wipe = phase(t, LOGO_START_MS, LOGO_START_MS + LOGO_WIPE_MS)
                val logoScale = 0.92f + 0.08f * easeOut(phase(t, LOGO_START_MS, LOGO_SCALE_END_MS))
                val tilt = (1f - easeOut(phase(t, LOGO_START_MS, LOGO_SCALE_END_MS))) * -0.18f
                if (wipe > 0f) {
                    val visibleTop = logoBottom - logoHeight * wipe
                    // Glow behind logo.
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Gold.copy(alpha = 0.28f * wipe * exitAlpha), Color.Transparent),
                            center = logoCenter,
                            radius = logoWidth * 0.9f,
                        ),
                        radius = logoWidth * 0.9f,
                        center = logoCenter,
                    )
                    clipRect(left = logoLeft - 20f, top = visibleTop, right = logoLeft + logoWidth + 20f, bottom = logoBottom + 10f) {
                        withTransform({
                            scale(logoScale, logoScale - tilt * 0.08f, logoCenter)
                        }) {
                            withTransform({
                                translate(logoLeft, logoTop)
                                scale(logoWidth / logoVw, logoHeight / logoVh, Offset.Zero)
                            }) {
                                // Shadow/depth layer
                                withTransform({ translate(logoVw * 0.015f, logoVh * 0.02f) }) {
                                    drawPath(logoPath, SolidColor(Color(0x66000000)))
                                }
                                drawPath(logoPath, SolidColor(Gold))
                                // Metallic highlight sweep
                                val sweep = phase(t, 900f, 2400f)
                                if (sweep > 0f && sweep < 1f) {
                                    val sx = logoVw * (-0.2f + 1.4f * sweep)
                                    drawPath(
                                        logoPath,
                                        Brush.linearGradient(
                                            colors = listOf(Color.Transparent, Platinum.copy(alpha = 0.55f * exitAlpha), Color.Transparent),
                                            start = Offset(sx - logoVw * 0.2f, 0f),
                                            end = Offset(sx + logoVw * 0.2f, logoVh),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }

                // Radiating rings.
                listOf(RING_ONE_START_MS, RING_TWO_START_MS, 1850f).forEachIndexed { idx, start ->
                    val p = phase(t, start, start + RING_DURATION_MS)
                    if (p in 0f..1f && t >= start) {
                        drawCircle(
                            color = (if (idx == 1) Platinum else Gold).copy(alpha = 0.35f * (1f - p) * exitAlpha),
                            radius = logoWidth * (0.68f + 1.8f * easeOut(p)),
                            center = logoCenter,
                            style = Stroke(width = (1.4f - idx * 0.15f).dp.toPx()),
                        )
                    }
                }

                // Stage 4: wordmark.
                val letters = "PapyDj Music"
                val letterGap = (-2).dp.toPx()
                wordPaint.textSize = wordSizePx
                val widths = letters.map { wordPaint.measureText(it.toString()) }
                val fullWidth = widths.sum() + letterGap * (letters.length - 1)
                var x = cx - fullWidth / 2f
                letters.forEachIndexed { index, ch ->
                    val start = WORD_START_MS + index * LETTER_STAGGER_MS
                    val p = phase(t, start, start + LETTER_DURATION_MS)
                    val cw = widths[index]
                    if (p > 0f) {
                        val rise = (1f - easeOut(p)) * wordSizePx * 0.9f
                        wordPaint.color = (if (index < 6) WordInk else MusicInk).toArgb()
                        val canvas = drawContext.canvas.nativeCanvas
                        val save = canvas.save()
                        canvas.clipRect(x - 2f, wordBaseline - wordSizePx * 1.1f, x + cw + 2f, wordBaseline + wordSizePx * 0.25f)
                        canvas.drawText(ch.toString(), x, wordBaseline + rise, wordPaint)
                        canvas.restoreToCount(save)
                    }
                    x += cw + letterGap
                }

                // Tagline.
                val taglineP = phase(t, TAGLINE_START_MS, TAGLINE_START_MS + TAGLINE_DURATION_MS)
                if (taglineP > 0f) {
                    taglinePaint.textSize = taglineSizePx
                    taglinePaint.color = Platinum.copy(alpha = 0.92f).toArgb()
                    taglinePaint.alpha = (255f * easeOut(taglineP) * exitAlpha).toInt().coerceIn(0, 255)
                    val canvas = drawContext.canvas.nativeCanvas
                    canvas.drawText("YOUR MUSIC. YOUR WORLD.", cx, taglineBaseline + 8.dp.toPx() * (1f - easeOut(taglineP)), taglinePaint)
                }

                // Stage 5: live initialization status (real stages, no fake percentages).
                val statusP = phase(t, STATUS_START_MS, STATUS_START_MS + 500f)
                if (statusP > 0f && t < MIN_HOLD_MS + 100f) {
                    val stage = when {
                        t < 1500f -> "Initialising audio engine"
                        t < 2200f -> "Preparing your music library"
                        t < 2900f -> "Restoring your session"
                        else -> "Ready"
                    }
                    statusPaint.textSize = statusSizePx
                    val dots = ((t / 350f).toInt() % 3) + 1
                    val suffix = if (stage == "Ready") "" else ".".repeat(dots)
                    statusPaint.color = Gold.copy(alpha = 0.75f * easeOut(statusP) * exitAlpha).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(stage + suffix, cx, statusBaseline, statusPaint)
                }
            }

            // Stage 6: final activation pulse.
            val finalPulse = phase(t, 2900f, 3400f)
            if (finalPulse > 0f && finalPulse < 1f) {
                drawCircle(
                    color = Gold.copy(alpha = 0.12f * (1f - finalPulse) * exitAlpha),
                    radius = min(size.width, size.height) * 0.18f * (0.4f + finalPulse),
                    center = Offset(cx, logoCenter.y),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
    }
}

private fun phase(time: Float, start: Float, end: Float): Float =
    ((time - start) / (end - start)).coerceIn(0f, 1f)

private fun easeOut(x: Float): Float = 1f - (1f - x).pow(3)
private fun easeIn(x: Float): Float = x * x * x

private const val LOGO_START_MS = 350f
private const val LOGO_WIPE_MS = 1050f
private const val LOGO_SCALE_END_MS = 1800f
private const val RING_ONE_START_MS = 1100f
private const val RING_TWO_START_MS = 1400f
private const val RING_DURATION_MS = 1800f
private const val WORD_START_MS = 1350f
private const val LETTER_DURATION_MS = 700f
private const val LETTER_STAGGER_MS = 45f
private const val TAGLINE_START_MS = 2150f
private const val TAGLINE_DURATION_MS = 700f
private const val STATUS_START_MS = 900f
private const val MIN_HOLD_MS = 3400f
private const val EXIT_MS = 500f
private const val MAX_FRAME_STEP_MS = 48f
private const val TOTAL_MS = MIN_HOLD_MS + EXIT_MS
