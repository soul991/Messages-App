package com.messages.app.ui.chat

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.messages.app.R
import com.messages.app.mms.MmsSender
import com.messages.core.io.BoundedRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class CapturePhase { READY, CHECKING, RECORDING, PREVIEW, SENDING }

// Serialize MediaRecorder/MediaPlayer blocking IPC off the main thread across dialog lifetimes
// so an old release() always completes before a new start() or cleanup finishes after onDispose.
@OptIn(ExperimentalCoroutinesApi::class)
private val VoiceIoDispatcher = Dispatchers.IO.limitedParallelism(1)
private val VoiceCleanupScope = CoroutineScope(SupervisorJob() + VoiceIoDispatcher)

/** The mic opens this dialog; only its explicit Send button can dispatch a clip. */
@Composable
internal fun VoiceRecordingDialog(
    address: String,
    subId: Int?,
    space: String,
    onDismiss: () -> Unit,
    onSubmitted: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(CapturePhase.READY) }
    var stopping by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<File?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var denied by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var sizeEvent by remember { mutableIntStateOf(0) }
    var errorEvent by remember { mutableIntStateOf(0) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    val handler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val session = remember(context) {
        VoiceCaptureSession(File(context.cacheDir, "voice")) {
            AndroidVoiceCaptureDevice(context,
                onSizeLimit = { handler.post { sizeEvent++ } },
                onFailure = { handler.post { errorEvent++ } },
            )
        }
    }

    fun stopPlayer() {
        val current = player
        player = null
        preparing = false
        playing = false
        if (current != null) {
            VoiceCleanupScope.launch {
                runCatching {
                    current.setOnPreparedListener(null)
                    current.setOnCompletionListener(null)
                    current.setOnErrorListener(null)
                    current.release()
                }
            }
        }
    }

    fun discard() {
        generation++
        stopping = false
        stopPlayer()
        preview = null
        VoiceCleanupScope.launch { session.discard() }
    }

    fun begin() {
        if (phase != CapturePhase.READY) return
        val gen = ++generation
        phase = CapturePhase.CHECKING
        notice = null
        scope.launch {
            val ready = VoiceTemporaryFiles.prepare(context.applicationContext)
            val limit = if (ready) withContext(Dispatchers.IO) { VoiceSizeLimit.forSubscription(context, subId) } else null
            if (gen != generation) return@launch
            if (!ready) notice = R.string.voice_recording_error
            if (phase != CapturePhase.CHECKING || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                phase = CapturePhase.READY
                return@launch
            }
            if (limit == null) {
                if (ready) notice = R.string.chat_voice_limit_unavailable
                phase = CapturePhase.READY
                return@launch
            }
            val started = withContext(VoiceIoDispatcher) { session.start(limit.clipBytes.toLong()) }
            if (gen != generation || phase != CapturePhase.CHECKING || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                if (started) VoiceCleanupScope.launch { session.discard() }
                if (gen == generation) phase = CapturePhase.READY
            } else if (started) {
                startedAt = SystemClock.elapsedRealtime()
                elapsed = 0
                phase = CapturePhase.RECORDING
            } else {
                notice = R.string.voice_recording_error
                phase = CapturePhase.READY
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) begin()
    }

    fun finishRecording() {
        if (phase != CapturePhase.RECORDING || stopping) return
        val gen = generation
        stopping = true
        scope.launch {
            val completed = withContext(VoiceIoDispatcher) { session.stop() }
            if (gen != generation) {
                if (completed != null) VoiceCleanupScope.launch { session.discard() }
                return@launch
            }
            stopping = false
            preview = completed
            if (completed == null) {
                notice = R.string.voice_recording_error
                phase = CapturePhase.READY
            } else {
                phase = CapturePhase.PREVIEW
            }
        }
    }

    LaunchedEffect(sizeEvent) { if (sizeEvent > 0) finishRecording() }
    LaunchedEffect(errorEvent) {
        if (errorEvent > 0 && phase == CapturePhase.RECORDING) {
            discard()
            notice = R.string.voice_recording_error
            phase = CapturePhase.READY
        }
    }
    LaunchedEffect(phase) {
        while (phase == CapturePhase.RECORDING) {
            elapsed = (SystemClock.elapsedRealtime() - startedAt) / 1000
            delay(500)
        }
    }
    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                if (phase == CapturePhase.CHECKING) {
                    generation++
                    phase = CapturePhase.READY
                }
                if (phase == CapturePhase.RECORDING) finishRecording()
                stopPlayer()
            } else if (event == Lifecycle.Event.ON_STOP && phase != CapturePhase.READY) {
                discard()
                onDismiss()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            discard()
        }
    }

    AlertDialog(
        properties = com.messages.app.ui.secret.secureDialogProperties(),
        onDismissRequest = { if (phase != CapturePhase.SENDING) { discard(); onDismiss() } },
        title = { Text(stringResource(R.string.voice_recording_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.voice_recording_cost), style = MaterialTheme.typography.bodyMedium)
                notice?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                if (denied) {
                    Text(stringResource(R.string.voice_recording_denied), modifier = Modifier.padding(top = 8.dp))
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")))
                            }
                        },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.voice_recording_open_settings))
                    }
                }
                when (phase) {
                    CapturePhase.READY -> TextButton(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
                            else permission.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.voice_recording_start)) }
                    CapturePhase.CHECKING -> Text(stringResource(R.string.voice_recording_checking), modifier = Modifier.padding(top = 12.dp))
                    CapturePhase.RECORDING -> {
                        Text(stringResource(R.string.voice_recording_status, DateUtils.formatElapsedTime(elapsed)), modifier = Modifier.padding(top = 12.dp))
                        TextButton(
                            enabled = !stopping,
                            onClick = ::finishRecording,
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.voice_recording_stop)) }
                    }
                    CapturePhase.PREVIEW -> TextButton(
                        enabled = !preparing,
                        onClick = {
                            if (playing) stopPlayer() else {
                                val file = preview
                                if (file != null) {
                                    val next = MediaPlayer()
                                    player = next
                                    preparing = true
                                    runCatching {
                                        next.setDataSource(file.absolutePath)
                                        next.setOnPreparedListener {
                                            if (player === it) { preparing = false; it.start(); playing = true }
                                        }
                                        next.setOnCompletionListener { if (player === it) stopPlayer() }
                                        next.setOnErrorListener { source, _, _ ->
                                            if (player === source) { stopPlayer(); notice = R.string.voice_recording_preview_error }
                                            true
                                        }
                                        next.prepareAsync()
                                    }.onFailure { stopPlayer(); notice = R.string.voice_recording_preview_error }
                                }
                            }
                        },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(if (preparing) R.string.voice_recording_preparing else if (playing) R.string.voice_recording_pause else R.string.voice_recording_play))
                    }
                    CapturePhase.SENDING -> Text(stringResource(R.string.voice_recording_sending), modifier = Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            if (phase == CapturePhase.PREVIEW) {
                Button(onClick = {
                    if (phase != CapturePhase.PREVIEW) return@Button
                    val file = preview ?: return@Button
                    stopPlayer()
                    phase = CapturePhase.SENDING
                    scope.launch {
                        val audio = withContext(Dispatchers.IO) { BoundedRead.readFile(file, MmsSender.MAX_ATTACHMENT_BYTES) }
                        if (audio == null) {
                            notice = R.string.voice_recording_unreadable
                            phase = CapturePhase.PREVIEW
                            return@launch
                        }
                        val result = try {
                            MmsSender.sendVoice(context, address, audio, subId, space)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            MmsSender.VoiceSendResult.NotStored
                        } finally { audio.fill(0) }
                        when (result) {
                            MmsSender.VoiceSendResult.CarrierDisabled -> { notice = R.string.chat_mms_disabled; phase = CapturePhase.PREVIEW }
                            MmsSender.VoiceSendResult.CarrierLimitUnavailable -> { notice = R.string.chat_voice_limit_unavailable; phase = CapturePhase.PREVIEW }
                            MmsSender.VoiceSendResult.TooLarge -> { notice = R.string.chat_voice_too_large; phase = CapturePhase.PREVIEW }
                            MmsSender.VoiceSendResult.NotStored -> { notice = R.string.voice_recording_store_failed; phase = CapturePhase.PREVIEW }
                            is MmsSender.VoiceSendResult.Stored -> { discard(); onSubmitted(result.submitted); onDismiss() }
                        }
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.voice_recording_send)) }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { discard(); onDismiss() },
                enabled = phase != CapturePhase.SENDING,
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
