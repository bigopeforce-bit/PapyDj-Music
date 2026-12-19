package com.nexamusic.music.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexamusic.music.constants.AudioEffectEightDSpeedKey
import com.nexamusic.music.constants.AudioEffectStyleKey
import com.nexamusic.music.constants.BitPerfectKey
import com.nexamusic.music.playback.audio.AudioEffectStyle
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.compat.TextButton
import com.nexamusic.music.utils.rememberPreference

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundEffectsDialog(onDismiss: () -> Unit) {
    val (bitPerfect) = rememberPreference(BitPerfectKey, false)
    val (effectStyleId, onEffectStyleIdChange) = rememberPreference(AudioEffectStyleKey, AudioEffectStyle.NONE.id)
    val (eightDSpeed, onEightDSpeedChange) = rememberPreference(AudioEffectEightDSpeedKey, 1.0f)
    val activeEffect = remember(effectStyleId) { AudioEffectStyle.fromId(effectStyleId) }

    DefaultDialog(
        onDismiss = onDismiss,
        title = { Text("Sound Effects") },
        buttons = {
            if (activeEffect != AudioEffectStyle.NONE && !bitPerfect) {
                TextButton(onClick = { onEffectStyleIdChange(AudioEffectStyle.NONE.id) }) {
                    Text("Reset")
                }
            }
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (bitPerfect) "Disabled while Bit-Perfect mode is active" else activeEffect.subtitle,
                style = AppTheme.typography.bodySmall,
                color = AppTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AudioEffectStyle.entries.forEach { effect ->
                    val isSelected = activeEffect == effect && !bitPerfect
                    FilterChip(
                        selected = isSelected,
                        enabled = !bitPerfect,
                        onClick = {
                            val next = if (isSelected && effect != AudioEffectStyle.NONE) AudioEffectStyle.NONE else effect
                            onEffectStyleIdChange(next.id)
                        },
                        label = { Text(effect.title) },
                    )
                }
            }

            if (activeEffect == AudioEffectStyle.EIGHT_D && !bitPerfect) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "8D Rotation Speed",
                            style = AppTheme.typography.labelMedium,
                            color = AppTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = String.format("%.1fx", eightDSpeed),
                            style = AppTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = eightDSpeed,
                        onValueChange = { onEightDSpeedChange(it) },
                        valueRange = 0.5f..2.5f,
                    )
                }
            }
        }
    }
}
