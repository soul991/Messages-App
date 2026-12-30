package com.messages.app.ui.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.telephony.SmsManager
import com.messages.app.sms.SmsManagers
import java.io.File

/** Android recorder; its owner handles permission and immediately discards on interruption. */
internal class AndroidVoiceCaptureDevice(
    context: Context,
    private val onSizeLimit: () -> Unit,
    private val onFailure: () -> Unit,
) : VoiceCaptureDevice {
    @Suppress("DEPRECATION")
    private val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()

    override fun start(file: File, maxBytes: Long) {
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        recorder.setAudioChannels(1)
        recorder.setAudioSamplingRate(44100)
        recorder.setAudioEncodingBitRate(64000)
        recorder.setOutputFile(file.absolutePath)
        recorder.setMaxFileSize(maxBytes)
        recorder.setOnInfoListener { _, what, _ ->
            if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) onSizeLimit()
        }
        recorder.setOnErrorListener { _, _, _ -> onFailure() }
        recorder.prepare()
        recorder.start()
    }

    override fun stop() = recorder.stop()
    override fun release() = recorder.release()
}

/** The PDU includes headers and possible other parts, so the clip cannot use the full limit. */
internal object VoiceSizeLimit {
    private const val MIN_PDU_BYTES = 48 * 1024
    private const val PDU_HEADROOM_BYTES = 32 * 1024
    private const val LOCAL_MAX_BYTES = 1_000_000

    fun clipBytes(carrierMaxBytes: Int): Int? =
        if (carrierMaxBytes < MIN_PDU_BYTES) null
        else minOf(carrierMaxBytes - PDU_HEADROOM_BYTES, LOCAL_MAX_BYTES)

    data class Limits(val pduBytes: Int, val clipBytes: Int)

    fun limits(carrierMaxBytes: Int): Limits? =
        clipBytes(carrierMaxBytes)?.let { Limits(carrierMaxBytes, it) }

    fun forSubscription(context: Context, subId: Int?): Limits? = try {
        val values = SmsManagers.forSubscription(context, subId).carrierConfigValues
        limits(values?.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0) ?: 0)
    } catch (_: Exception) {
        null
    }

    fun pduFits(pduSize: Int, limits: Limits): Boolean =
        pduSize > 0 && pduSize <= limits.pduBytes
}
