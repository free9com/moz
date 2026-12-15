package com.readaloud.app.ui.listen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.readaloud.app.data.db.VoiceEntity
import com.readaloud.app.playback.PlaybackStatus
import com.readaloud.app.playback.PlaybackUiState

/** 阅读页底部弹出的朗读控制条：只显示音色、倍速与播放控制，正文仍保持原来的阅读视图。 */
@Composable
fun ListenPanel(vm: ListenViewModel) {
    val state by vm.playerState.collectAsStateWithLifecycle()
    val voices by vm.voices.collectAsStateWithLifecycle()
    val currentVoiceId by vm.currentVoiceId.collectAsStateWithLifecycle()

    Surface(shadowElevation = 10.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                VoiceSelector(voices, currentVoiceId, vm::cycleVoice)
            }
            // 中间三个播放按钮保持原来的顺序与大小，两侧等宽让它们始终居中。
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = vm::previous,
                    enabled = state.status != PlaybackStatus.IDLE,
                ) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "上一段")
                }
                FilledIconButton(onClick = vm::toggle, modifier = Modifier.size(56.dp)) {
                    if (state.status == PlaybackStatus.PLAYING) {
                        Icon(Icons.Filled.Pause, contentDescription = "暂停")
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "播放")
                    }
                }
                IconButton(onClick = vm::next) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "下一段")
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                SpeedSelector(state.speed, vm::setSpeed)
            }
        }
    }
}

@Composable
private fun VoiceSelector(
    voices: List<VoiceEntity>,
    currentVoiceId: String,
    onVoice: () -> Unit,
) {
    val name = voices.firstOrNull { it.id == currentVoiceId }?.name ?: "音色"
    TextButton(onClick = onVoice, enabled = voices.isNotEmpty()) {
        Text(name)
    }
}

@Composable
private fun SpeedSelector(speed: Float, onSpeed: (Float) -> Unit) {
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.8f, 2.0f)
    val index = speeds.indexOfFirst { it == speed }.let { if (it < 0) 1 else it }
    TextButton(onClick = { onSpeed(speeds[(index + 1) % speeds.size]) }) {
        Text("${speed}x")
    }
}
