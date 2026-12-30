package com.nexamusic.music.autodj.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexamusic.music.autodj.AutonomousDjHost
import com.nexamusic.music.autodj.AutonomousDjViewModel
import com.nexamusic.music.autodj.DjDuration
import com.nexamusic.music.autodj.DjEnergy
import com.nexamusic.music.autodj.DjGenre
import com.nexamusic.music.autodj.DjMixStyle

private val Night = Color(0xFF090A18)
private val Purple = Color(0xFF8B5CF6)
private val Cyan = Color(0xFF22D3EE)

@Composable
fun AutonomousDjScreen(
    host: AutonomousDjHost,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vm: AutonomousDjViewModel = viewModel(
        factory = AutonomousDjViewModelFactory(host)
    )
    val state by vm.ui.collectAsState()
    val playback by vm.playback.collectAsState()

    Column(
        modifier = modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Night, Color(0xFF15102B), Night)))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PAPYDJ-MUSIC", color = Cyan, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text("Your AI DJ is ready", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                Text("Choose a vibe. I'll find the tracks and mix them.", color = Color.LightGray)
            }
            OutlinedButton(onClick = onClose) { Text("Close") }
        }

        SectionTitle("WHAT SHOULD I PLAY?")
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().height(390.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            userScrollEnabled = false
        ) {
            items(DjGenre.entries) { genre ->
                val selected = genre in state.selectedGenres
                Card(
                    modifier = Modifier.fillMaxWidth().height(82.dp)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) Cyan else Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(18.dp)
                        )
                        .clickable { vm.toggleGenre(genre) },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) Purple.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.06f)
                    )
                ) {
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center) {
                        Text("${genre.emoji}  ${genre.label}", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(genre.description, color = Color.LightGray, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }

        SectionTitle("MIXING STYLE")
        ChoiceRow(DjMixStyle.entries.map { it.label to (it == state.style) }) { index ->
            vm.setStyle(DjMixStyle.entries[index])
        }

        SectionTitle("PARTY ENERGY")
        ChoiceRow(DjEnergy.entries.map { it.label to (it == state.energy) }) { index ->
            vm.setEnergy(DjEnergy.entries[index])
        }
        Text(state.energy.description, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)

        SectionTitle("MIXTAPE LENGTH")
        ChoiceRow(DjDuration.entries.map { it.label to (it == state.duration) }) { index ->
            vm.setDuration(DjDuration.entries[index])
        }

        SettingRow("Include DJ hype samples", state.includeHype, vm::setHype)
        SettingRow("Use local library only", state.preferLocalLibrary, vm::setLocalOnly)

        if (state.error != null) {
            Text(state.error!!, color = Color(0xFFFF8A80), fontWeight = FontWeight.SemiBold)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.07f)),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("AI DJ STATUS", color = Cyan, fontWeight = FontWeight.Bold)
                Text(state.progress, color = Color.White)
                if (playback.currentTitle != null) {
                    Text("NOW PLAYING: ${playback.currentTitle} — ${playback.currentArtist.orEmpty()}", color = Color.White)
                }
                if (playback.nextTitle != null) Text("UP NEXT: ${playback.nextTitle}", color = Color.LightGray)
                Text(playback.status, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            }
        }

        Button(
            onClick = { if (state.isRunning) vm.stop() else vm.start() },
            enabled = !state.isWorking,
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Purple)
        ) {
            if (state.isWorking) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.size(10.dp))
                Text("PREPARING YOUR MIXTAPE", fontWeight = FontWeight.Bold)
            } else {
                Text(if (state.isRunning) "STOP AI DJ" else "🔥  START MY MIXTAPE", fontWeight = FontWeight.ExtraBold)
            }
        }

        if (state.isRunning) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::pause, modifier = Modifier.weight(1f)) { Text("Pause") }
                OutlinedButton(onClick = vm::resume, modifier = Modifier.weight(1f)) { Text("Resume") }
                OutlinedButton(onClick = vm::next, modifier = Modifier.weight(1f)) { Text("Next") }
            }
        }
        Text(
            "Music availability depends on your local library and authorised connected sources.",
            color = Color.Gray,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Cyan, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
}

@Composable
private fun ChoiceRow(options: List<Pair<String, Boolean>>, onSelected: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        options.chunked(3).forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEachIndexed { columnIndex, (label, selected) ->
                    val index = rowIndex * 3 + columnIndex
                    OutlinedButton(
                        onClick = { onSelected(index) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (selected) Cyan else Color.White
                        )
                    ) { Text(label, style = MaterialTheme.typography.labelSmall) }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

private class AutonomousDjViewModelFactory(
    private val host: AutonomousDjHost
) : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AutonomousDjViewModel::class.java)) {
            return AutonomousDjViewModel(host) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
