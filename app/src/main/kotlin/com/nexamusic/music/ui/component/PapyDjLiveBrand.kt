package com.nexamusic.music.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nexamusic.music.R
import com.nexamusic.music.constants.ReduceDynamicBlurKey
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.theme.AppleTokens
import com.nexamusic.music.utils.ThermalGuard
import com.nexamusic.music.utils.rememberPreference
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.sin

/**
 * Live PAPYDJ logo/name animation shared by Home, player, and large titles.
 *
 * One throttled phase drives the logo pulse, gold glow, floating shift and the
 * gold/red name shimmer. Values are read inside draw/graphicsLayer lambdas so
 * animation never recomposes the composable, and the frame rate steps down when
 * the phone warms up or Battery Saver is on.
 */
@Composable
fun PapyDjLiveBrand(
    modifier: Modifier = Modifier,
    logoSize: Dp = 52.dp,
    showEdition: Boolean = true,
    compact: Boolean = false,
) {
    val (reduceMotion) = rememberPreference(ReduceDynamicBlurKey, false)
    val motionFrozen = LocalAppMotionFrozen.current.value
    val lifecycleOwner = LocalLifecycleOwner.current
    val phase = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(lifecycleOwner, motionFrozen, reduceMotion) {
        if (reduceMotion || motionFrozen) return@LaunchedEffect
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale <= 0f) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastFrame = withFrameNanos { it }
            while (currentCoroutineContext().isActive) {
                val frame = withFrameNanos { it }
                val minInterval = if (ThermalGuard.reducedState().value) {
                    BrandThermalFrameIntervalNanos
                } else {
                    BrandFrameIntervalNanos
                }
                if (frame - lastFrame < minInterval) continue
                val dt = ((frame - lastFrame) / 1_000_000_000f).coerceAtMost(0.25f) / scale
                phase.floatValue = (phase.floatValue + dt) % 3600f
                lastFrame = frame
            }
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.papydj_brand_logo),
            contentDescription = "PapyDj logo",
            modifier = Modifier
                .size(logoSize)
                .graphicsLayer {
                    val p = phase.floatValue
                    val pulse = brandPulse(p)
                    scaleX = pulse
                    scaleY = pulse
                    translationY = brandShift(p) * 0.15f
                    shape = RoundedCornerShape(logoSize * 0.28f)
                    clip = true
                }
                .clip(RoundedCornerShape(logoSize * 0.28f))
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                AppleTokens.AccentGold.copy(alpha = brandGlow(phase.floatValue)),
                                Color.Transparent,
                            ),
                        ),
                        radius = size.minDimension * 0.95f,
                    )
                },
            contentScale = ContentScale.Crop,
        )
        Column {
            Text(
                text = "PAPYDJ",
                style = (if (compact) AppTheme.typography.titleLarge else AppTheme.typography.headlineMedium).copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                ),
                color = AppleTokens.AccentGold,
                modifier = Modifier.graphicsLayer {
                    alpha = (0.88f + brandGlow(phase.floatValue) * 0.25f).coerceIn(0f, 1f)
                },
            )
            if (showEdition) {
                Text(
                    text = "BLACK DIAMOND EDITION",
                    style = AppTheme.typography.labelSmall.copy(letterSpacing = if (compact) 1.2.sp else 2.sp),
                    color = AppleTokens.AccentRed,
                    modifier = Modifier.graphicsLayer {
                        alpha = (0.75f + brandGlow(phase.floatValue) * 0.35f).coerceIn(0f, 1f)
                    },
                )
            }
        }
    }
}

@Composable
fun PapyDjBrandLive(
    logoSize: Dp = 20.dp,
    showName: Boolean = true,
) {
    PapyDjLiveBrand(
        logoSize = logoSize,
        showEdition = false,
        compact = true,
    )
}

private const val BrandFrameIntervalNanos = 50_000_000L
private const val BrandThermalFrameIntervalNanos = 125_000_000L
private val BrandTau = (2 * PI).toFloat()

private fun brandPulse(phase: Float): Float = 1.01f + 0.05f * sin(phase * BrandTau / 1.8f)
private fun brandGlow(phase: Float): Float = 0.365f + 0.185f * sin(phase * BrandTau / 1.6f)
private fun brandShift(phase: Float): Float = 18f * sin(phase * BrandTau / 2.6f)
