package com.example.auracast.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import com.example.auracast.diagnostics.DiagnosticLogStore
import com.example.auracast.protocol.AudioCaptureState
import com.example.auracast.protocol.AudioStatusInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Captures internal device playback audio via Android 10+ AudioPlaybackCapture,
 * encodes frames to Opus using MediaCodec (with PCM fallback framing header),
 * and reports when apps disallow audio playback capture.
 */
class PlaybackAudioCaptureController(
    private val logs: DiagnosticLogStore
) {
    private val _status = MutableStateFlow(AudioStatusInfo(AudioCaptureState.IDLE))
    val status: StateFlow<AudioStatusInfo> = _status.asStateFlow()

    @Volatile
    private var isMuted: Boolean = false
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var opusEncoder: MediaCodec? = null

    fun setMuted(muted: Boolean) {
        isMuted = muted
        val current = _status.value
        if (current.state == AudioCaptureState.ACTIVE || current.state == AudioCaptureState.MUTED) {
            _status.value = current.copy(
                state = if (muted) AudioCaptureState.MUTED else AudioCaptureState.ACTIVE,
                detail = if (muted) "Muted from control bar" else "Streaming device playback"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        mediaProjection: MediaProjection,
        sampleRateHz: Int = 48_000,
        stereo: Boolean = true,
        bitrateKbps: Int = 128,
        onEncodedPacket: (timestampUs: Long, isOpus: Boolean, payload: ByteArray) -> Unit
    ) {
        stop()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _status.value = AudioStatusInfo(
                state = AudioCaptureState.UNSUPPORTED_OS,
                detail = "Internal playback audio capture requires Android 10 or newer."
            )
            logs.warn("AudioCapture", "AudioPlaybackCapture unavailable on API ${Build.VERSION.SDK_INT}")
            return
        }

        val channelMask = if (stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val channelCount = if (stereo) 2 else 1
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRateHz,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val captureConfig = try {
            AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
        } catch (t: Throwable) {
            logs.error("AudioCapture", "Failed to build AudioPlaybackCaptureConfiguration: ${t.message}")
            _status.value = AudioStatusInfo(
                state = AudioCaptureState.PERMISSION_MISSING,
                detail = "Record audio permission or active MediaProjection is required."
            )
            return
        }

        val record = try {
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRateHz)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(minBuffer * 2)
                .build()
        } catch (se: SecurityException) {
            logs.error("AudioCapture", "RECORD_AUDIO permission missing: ${se.message}")
            _status.value = AudioStatusInfo(
                state = AudioCaptureState.PERMISSION_MISSING,
                detail = "Grant Microphone / Record Audio permission to mirror app audio."
            )
            return
        } catch (t: Throwable) {
            logs.error("AudioCapture", "AudioRecord creation failed: ${t.message}")
            _status.value = AudioStatusInfo(
                state = AudioCaptureState.IDLE,
                detail = "Audio capture initialization failed: ${t.message}"
            )
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            _status.value = AudioStatusInfo(
                state = AudioCaptureState.PERMISSION_MISSING,
                detail = "AudioRecord failed to initialize on this device."
            )
            return
        }

        audioRecord = record
        val encoder = createOpusEncoder(sampleRateHz, channelCount, bitrateKbps * 1000)
        opusEncoder = encoder

        _status.value = AudioStatusInfo(
            state = if (isMuted) AudioCaptureState.MUTED else AudioCaptureState.ACTIVE,
            sampleRateHz = sampleRateHz,
            channels = channelCount,
            detail = if (encoder != null) "Opus hardware/system encoder active" else "PCM stream active"
        )
        logs.info("AudioCapture", "Started AudioPlaybackCapture ${sampleRateHz}Hz ${channelCount}ch (${bitrateKbps}kbps)")

        captureJob = scope.launch(Dispatchers.IO) {
            val frameSamplesPerChannel = sampleRateHz / 50 // 20ms frame
            val pcmFrameBytes = frameSamplesPerChannel * channelCount * 2
            val pcmBuffer = ByteArray(pcmFrameBytes)
            var silentFrameStreak = 0
            var reportedRestrictedHint = false

            try {
                record.startRecording()
                encoder?.start()
                val codecInfo = MediaCodec.BufferInfo()

                while (isActive) {
                    val read = record.read(pcmBuffer, 0, pcmBuffer.size, AudioRecord.READ_BLOCKING)
                    if (read <= 0) continue

                    val timestampUs = System.nanoTime() / 1000L
                    if (isMuted) {
                        pcmBuffer.fill(0, 0, read)
                    } else {
                        val peak = maxPcmAmplitude(pcmBuffer, read)
                        if (peak == 0) {
                            silentFrameStreak++
                            // Prolonged digital-zero audio while active may indicate protected app playback
                            if (silentFrameStreak == 250 && !reportedRestrictedHint) {
                                reportedRestrictedHint = true
                                _status.value = _status.value.copy(
                                    state = AudioCaptureState.PROHIBITED_BY_APP,
                                    detail = "Silence detected — active app may prohibit AudioPlaybackCapture."
                                )
                            }
                        } else {
                            silentFrameStreak = 0
                            if (reportedRestrictedHint || _status.value.state == AudioCaptureState.PROHIBITED_BY_APP) {
                                reportedRestrictedHint = false
                                _status.value = _status.value.copy(
                                    state = AudioCaptureState.ACTIVE,
                                    detail = "Streaming device playback"
                                )
                            }
                        }
                    }

                    if (encoder != null) {
                        encodeAndEmit(encoder, codecInfo, pcmBuffer, read, timestampUs, onEncodedPacket)
                    } else {
                        onEncodedPacket(timestampUs, false, pcmBuffer.copyOf(read))
                    }
                }
            } catch (t: Throwable) {
                if (isActive) {
                    logs.error("AudioCapture", "Audio capture loop error: ${t.message}")
                }
            } finally {
                releaseResources()
            }
        }
    }

    private fun createOpusEncoder(sampleRateHz: Int, channelCount: Int, bitrateBps: Int): MediaCodec? {
        return runCatching {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRateHz, channelCount).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
        }.onFailure {
            logs.warn("AudioCapture", "Opus MediaCodec unavailable, falling back to raw PCM: ${it.message}")
        }.getOrNull()
    }

    private fun encodeAndEmit(
        encoder: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        pcm: ByteArray,
        length: Int,
        ptsUs: Long,
        onEncodedPacket: (Long, Boolean, ByteArray) -> Unit
    ) {
        val inputIndex = encoder.dequeueInputBuffer(5_000)
        if (inputIndex >= 0) {
            val inputBuffer = encoder.getInputBuffer(inputIndex)
            inputBuffer?.clear()
            inputBuffer?.put(pcm, 0, length)
            encoder.queueInputBuffer(inputIndex, 0, length, ptsUs, 0)
        }

        var outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
        while (outputIndex >= 0) {
            val outBuffer = encoder.getOutputBuffer(outputIndex)
            if (outBuffer != null && bufferInfo.size > 0 &&
                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
            ) {
                val packet = ByteArray(bufferInfo.size)
                outBuffer.position(bufferInfo.offset)
                outBuffer.get(packet)
                onEncodedPacket(bufferInfo.presentationTimeUs, true, packet)
            }
            encoder.releaseOutputBuffer(outputIndex, false)
            outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
        }
    }

    private fun maxPcmAmplitude(bytes: ByteArray, length: Int): Int {
        val shorts = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var peak = 0
        while (shorts.hasRemaining()) {
            val sample = abs(shorts.get().toInt())
            if (sample > peak) peak = sample
            if (peak > 8) return peak
        }
        return peak
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        releaseResources()
        _status.value = AudioStatusInfo(AudioCaptureState.IDLE)
    }

    private fun releaseResources() {
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { opusEncoder?.stop() }
        runCatching { opusEncoder?.release() }
        opusEncoder = null
    }
}
