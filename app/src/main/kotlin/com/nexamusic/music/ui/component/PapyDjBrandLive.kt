package com.nexamusic.music.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexamusic.music.R
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.foundation.IosTheme

/**
 * Small live branding row: animated logo + app name. Used across app pages.
 */
@Composable
fun PapyDjBrandLive(
    modifier: Modifier = Modifier,
    logoSize: Dp = 22.dp,
    showName: Boolean = true,
) {
    val t by rememberInfiniteTransition(label = "papydjBrand").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val scale = 0.96f + (t * 0.08f)
    val glow = 0.75f + (t * 0.25f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "PapyDj logo",
            modifier = Modifier
                .size(logoSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    alpha = glow
                    shadowElevation = 10f * t
                }
                .clip(RoundedCornerShape(6.dp)),
        )
        if (showName) {
            Text(
                text = "PapyDj Music",
                color = IosTheme.colors.label.copy(alpha = 0.92f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.graphicsLayer { alpha = 0.85f + (t * 0.15f) },
            )
        }
    }
}
