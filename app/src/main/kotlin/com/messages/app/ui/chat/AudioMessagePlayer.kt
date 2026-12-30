package com.messages.app.ui.chat

import android.media.MediaDataSource
import android.media.MediaPlayer
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.messages.app.R
import com.messages.core.db.Spaces
import com.messages.core.media.MediaRef
import com.messages.core.media.PlainMmsMedia
import com.messages.core.media.PlainPduMedia
import com.messages.core.secret.LockedPduMedia
import com.messages.core.secret.LockedVoiceMedia
import com.messages.core.secret.LockedMmsMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** MediaPlayer reads encrypted locked audio in memory, never through a public URI. */
internal class WipingAudioSource(private val bytes: ByteArray) : MediaDataSource() {
    override fun getSize(): Long = bytes.size.toLong()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || position >= bytes.size) return -1
        if (size == 0) return 0
        val count = minOf(size, bytes.size - position.toInt())
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }
    override fun close() { bytes.fill(0) }
}

private enum class PlaybackState { IDLE, LOADING, PLAYING, PAUSED, ERROR }

@Composable
internal fun AudioMessagePlayer(mediaRef: String, space: String, contentColor: Color, enabled: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var state by remember(mediaRef, space) { mutableStateOf(PlaybackState.IDLE) }
    var player by remember(mediaRef, space) { mutableStateOf<MediaPlayer?>(null) }
    var memory by remember(mediaRef, space) { mutableStateOf<WipingAudioSource?>(null) }
    var generation by remember(mediaRef, space) { mutableIntStateOf(0) }
    var position by remember(mediaRef, space) { mutableIntStateOf(0) }
    var duration by remember(mediaRef, space) { mutableIntStateOf(0) }

    fun release(reset: Boolean = true) {
        generation++
        val old = player
        player = null
        runCatching { old?.setOnPreparedListener(null); old?.setOnCompletionListener(null); old?.setOnErrorListener(null); old?.release() }
        memory?.close()
        memory = null
        if (reset) { state = PlaybackState.IDLE; position = 0; duration = 0 }
    }

    fun fail() { release(); state = PlaybackState.ERROR }

    fun start() {
        val file = MediaRef.asFile(mediaRef)
        val protectedBundle = file?.let(LockedMmsMedia::isProtected) == true
        val plainBundle = file?.let(PlainMmsMedia::isBundle) == true
        val protectedPdu = file?.let(LockedPduMedia::isProtected) == true
        val plainPdu = file?.let(PlainPduMedia::isPdu) == true
        val encrypted = protectedBundle || protectedPdu || file?.let(LockedVoiceMedia::isLockedVoice) == true
        if (space == Spaces.LOCKED && !encrypted) { fail(); return }
        val requested = ++generation
        state = PlaybackState.LOADING
        scope.launch {
            val memoryBacked = encrypted || plainBundle || plainPdu
            val bytes = if (memoryBacked && file != null) withContext(Dispatchers.IO) {
                val part = when {
                    protectedBundle -> LockedMmsMedia.readPrimary(context, file)
                    plainBundle -> PlainMmsMedia.readPrimary(file)
                    protectedPdu -> LockedPduMedia.readPrimary(context, file)
                    plainPdu -> PlainPduMedia.readPrimary(file)
                    else -> null
                }
                if (protectedBundle || plainBundle || protectedPdu || plainPdu) {
                    if (part != null && part.mimeType.startsWith("audio/")) part.data
                    else { part?.data?.fill(0); null }
                } else LockedVoiceMedia.read(context, file)
            } else null
            if (requested != generation || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                bytes?.fill(0)
                return@launch
            }
            if (memoryBacked && bytes == null) { fail(); return@launch }
            val next = MediaPlayer()
            player = next
            try {
                if (bytes != null) {
                    val source = WipingAudioSource(bytes)
                    memory = source
                    next.setDataSource(source)
                } else if (file != null) {
                    next.setDataSource(file.absolutePath)
                } else {
                    next.setDataSource(context, Uri.parse(mediaRef))
                }
                next.setOnPreparedListener {
                    if (player === it && requested == generation) {
                        runCatching {
                            duration = it.duration.coerceAtLeast(0)
                            it.start()
                            state = PlaybackState.PLAYING
                        }.onFailure { fail() }
                    }
                }
                next.setOnCompletionListener { if (player === it) release() }
                next.setOnErrorListener { source, _, _ -> if (player === source) fail(); true }
                next.prepareAsync()
            } catch (_: Exception) { fail() }
        }
    }

    LaunchedEffect(enabled) { if (!enabled) release() }
    LaunchedEffect(state, player) {
        while (state == PlaybackState.PLAYING) {
            position = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0).coerceAtLeast(0)
            delay(250)
        }
    }
    DisposableEffect(lifecycle, mediaRef, space) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) release() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); release() }
    }

    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = enabled && state != PlaybackState.LOADING, onClick = {
            when (state) {
                PlaybackState.PLAYING -> runCatching { player?.pause(); state = PlaybackState.PAUSED }.onFailure { fail() }
                PlaybackState.PAUSED -> runCatching { player?.start(); state = PlaybackState.PLAYING }.onFailure { fail() }
                PlaybackState.IDLE, PlaybackState.ERROR -> start()
                PlaybackState.LOADING -> Unit
            }
        }) {
            val paused = state != PlaybackState.PLAYING
            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                contentDescription = stringResource(if (paused) R.string.voice_message_play else R.string.voice_message_pause),
                tint = contentColor)
        }
        val label = when (state) {
            PlaybackState.LOADING -> stringResource(R.string.voice_message_loading)
            PlaybackState.ERROR -> stringResource(R.string.voice_message_unavailable)
            PlaybackState.PLAYING, PlaybackState.PAUSED ->
                "${DateUtils.formatElapsedTime(position / 1000L)} / ${DateUtils.formatElapsedTime(duration / 1000L)}"
            PlaybackState.IDLE -> stringResource(R.string.voice_message_label)
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, color = contentColor)
    }
}
