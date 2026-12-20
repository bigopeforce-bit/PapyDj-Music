package com.nexamusic.music.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.nexamusic.music.constants.CanvasThumbnailAnimationKey
import com.nexamusic.music.constants.LiquidGlassChromaticAberrationKey
import com.nexamusic.music.constants.LiquidGlassDepthEffectKey
import com.nexamusic.music.constants.ReduceDynamicBlurKey
import com.nexamusic.music.constants.SwipeThumbnailKey
import com.nexamusic.music.ui.component.SwitchPreference
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.foundation.IosTheme
import com.nexamusic.music.utils.rememberPreference

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MotionFeelSettings(
    navController: NavController,
    @Suppress("UNUSED_PARAMETER") scrollBehavior: TopAppBarScrollBehavior,
) {
    val (canvasThumbAnim, onCanvasThumbAnim) = rememberPreference(CanvasThumbnailAnimationKey, defaultValue = true)
    val (swipeThumbnail, onSwipeThumbnail) = rememberPreference(SwipeThumbnailKey, defaultValue = true)
    val (reduceBlur, onReduceBlur) = rememberPreference(ReduceDynamicBlurKey, defaultValue = false)
    val (glassChromatic, onGlassChromatic) = rememberPreference(LiquidGlassChromaticAberrationKey, defaultValue = true)
    val (glassDepth, onGlassDepth) = rememberPreference(LiquidGlassDepthEffectKey, defaultValue = true)

    SettingsPage(
        navController = navController,
        title = "Motion & feel",
    ) {
        SectionLabel("Motion")
        SwitchPreference(
            title = { Text("Canvas thumbnail animation") },
            description = "Animate canvas artwork thumbnails.",
            checked = canvasThumbAnim,
            onCheckedChange = onCanvasThumbAnim,
        )
        SwitchPreference(
            title = { Text("Swipe thumbnail to change song") },
            description = "Swipe the player artwork to go next/previous.",
            checked = swipeThumbnail,
            onCheckedChange = onSwipeThumbnail,
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Feel")
        SwitchPreference(
            title = { Text("Reduce blur effects") },
            description = "Turn off blur for a snappier, simpler feel.",
            checked = reduceBlur,
            onCheckedChange = onReduceBlur,
        )
        SwitchPreference(
            title = { Text("Glass chromatic aberration") },
            description = "Color fringe on liquid glass surfaces.",
            checked = glassChromatic,
            onCheckedChange = onGlassChromatic,
        )
        SwitchPreference(
            title = { Text("Glass depth effect") },
            description = "Depth response on liquid glass surfaces.",
            checked = glassDepth,
            onCheckedChange = onGlassDepth,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        color = IosTheme.colors.secondaryLabel,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
    )
}
