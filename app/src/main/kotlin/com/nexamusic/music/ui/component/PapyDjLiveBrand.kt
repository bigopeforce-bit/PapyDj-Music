package com.nexamusic.music.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.nexamusic.music.R
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.theme.AppleTokens

@Composable
fun PapyDjLiveBrand(
    modifier: Modifier = Modifier,
    logoSize: Dp = 52.dp,
    showEdition: Boolean = true,
    compact: Boolean = false,
) {
    val t = rememberInfiniteTransition(label = "papybrand")
    val pulse by t.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val glow by t.animateFloat(
        initialValue = 0.18f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse),
        label = "glow",
    )
    val shift by t.animateFloat(
        initialValue = -18f,
        targetValue = 18f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Reverse),
        label = "shift",
    )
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
                    scaleX = pulse
                    scaleY = pulse
                    translationY = shift * 0.15f
                    shadowElevation = 18f
                    shape = RoundedCornerShape(logoSize * 0.28f)
                    clip = true
                }
                .clip(RoundedCornerShape(logoSize * 0.28f))
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(AppleTokens.AccentGold.copy(alpha = glow), Color.Transparent)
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
                modifier = Modifier.graphicsLayer { alpha = 0.88f + (glow * 0.25f) }
            )
            if (showEdition) {
                Text(
                    text = "BLACK DIAMOND EDITION",
                    style = AppTheme.typography.labelSmall.copy(letterSpacing = if (compact) 1.2.sp else 2.sp),
                    color = AppleTokens.AccentRed.copy(alpha = 0.75f + glow * 0.35f),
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
