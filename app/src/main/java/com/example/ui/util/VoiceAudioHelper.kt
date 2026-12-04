package com.example.ui.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.roundToInt

data class RecordedVoice(
    val base64: String,
    val durationSec: Int
)

data class VoicePlaybackState(
    val messageId: String? = null,
    val isPlaying: Boolean = false,
    val currentPositionMs: Int = 0,
    val durationMs: Int = 0
)

fun formatVoiceDuration(seconds: Int): String {
    val safeSec = seconds.coerceAtLeast(0)
    val mins = safeSec / 60
    val secs = safeSec % 60
    return "%d:%02d".format(mins, secs)
}

class VoiceRecorderController(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L
    private var recordingActive: Boolean = false

    fun startRecording(): Result<Unit> {
        cancelRecording()
        return try {
            val file = File(context.cacheDir, "voice_rec_${System.currentTimeMillis()}.m4a")
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(24000)
                setAudioChannels(1)
                setMaxDuration(MAX_DURATION_MS)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            outputFile = file
            startedAtMs = System.currentTimeMillis()
            recordingActive = true
            Result.success(Unit)
        } catch (e: Exception) {
            cancelRecording()
            Result.failure(e)
        }
    }

    fun getNormalizedAmplitude(): Float {
        if (!recordingActive) return 0f
        return try {
            val amp = recorder?.maxAmplitude ?: 0
            (amp.toFloat() / 18000f).coerceIn(0.08f, 1f)
        } catch (_: Exception) {
            0.08f
        }
    }

    fun getElapsedSeconds(): Int {
        if (!recordingActive || startedAtMs <= 0L) return 0
        val elapsedMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
        return (elapsedMs / 1000L).toInt().coerceAtMost(MAX_DURATION_SEC)
    }

    fun stopRecording(): Result<RecordedVoice> {
        val activeRecorder = recorder
        val file = outputFile
        if (!recordingActive || activeRecorder == null || file == null) {
            cancelRecording()
            return Result.failure(IllegalStateException("Gravação não está ativa."))
        }

        val elapsedMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1000L)
        val durationSec = (elapsedMs / 1000.0).roundToInt().coerceIn(1, MAX_DURATION_SEC)

        recordingActive = false
        recorder = null
        outputFile = null
        startedAtMs = 0L

        return try {
            try {
                activeRecorder.stop()
            } catch (stopError: RuntimeException) {
                // MediaRecorder throws if stopped too quickly before receiving valid audio frames
                file.delete()
                return Result.failure(IllegalStateException("Gravação muito curta. Segure um pouco mais.", stopError))
            } finally {
                try {
                    activeRecorder.reset()
                    activeRecorder.release()
                } catch (_: Exception) {
                }
            }

            if (!file.exists() || file.length() < 32L) {
                file.delete()
                return Result.failure(IllegalStateException("Nenhum áudio capturado."))
            }

            val bytes = file.readBytes()
            file.delete()

            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            if (encoded.length > MAX_BASE64_LENGTH) {
                return Result.failure(IllegalStateException("Áudio muito grande. Tente uma mensagem mais curta."))
            }
            Result.success(RecordedVoice(base64 = encoded, durationSec = durationSec))
        } catch (e: Exception) {
            file.delete()
            Result.failure(e)
        }
    }

    fun cancelRecording() {
        val activeRecorder = recorder
        val file = outputFile
        recordingActive = false
        recorder = null
        outputFile = null
        startedAtMs = 0L

        if (activeRecorder != null) {
            try {
                activeRecorder.stop()
            } catch (_: Exception) {
            }
            try {
                activeRecorder.reset()
                activeRecorder.release()
            } catch (_: Exception) {
            }
        }
        try {
            file?.delete()
        } catch (_: Exception) {
        }
    }

    fun release() {
        cancelRecording()
    }

    companion object {
        const val MAX_DURATION_SEC = 60
        private const val MAX_DURATION_MS = MAX_DURATION_SEC * 1000
        private const val MAX_BASE64_LENGTH = 445_000
    }
}

class VoicePlayerController(private val context: Context) {

    private var player: MediaPlayer? = null
    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    fun togglePlay(
        messageId: String,
        audioBase64: String,
        fallbackDurationSec: Int
    ): Result<Unit> {
        val current = _playbackState.value
        val activePlayer = player

        if (current.messageId == messageId && activePlayer != null) {
            return try {
                if (activePlayer.isPlaying) {
                    activePlayer.pause()
                    _playbackState.value = current.copy(
                        isPlaying = false,
                        currentPositionMs = activePlayer.currentPosition
                    )
                } else {
                    activePlayer.start()
                    _playbackState.value = current.copy(isPlaying = true)
                }
                Result.success(Unit)
            } catch (e: Exception) {
                stop()
                Result.failure(e)
            }
        }

        stop()

        return try {
            val safeId = messageId.replace(Regex("[^A-Za-z0-9_-]"), "").take(32)
            val cacheFile = File(context.cacheDir, "voice_play_$safeId.m4a")
            if (!cacheFile.exists() || cacheFile.length() == 0L) {
                val decodedBytes = Base64.decode(audioBase64, Base64.DEFAULT)
                cacheFile.writeBytes(decodedBytes)
            }

            val mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(cacheFile.absolutePath)
                prepare()
                setOnCompletionListener {
                    _playbackState.value = VoicePlaybackState(
                        messageId = messageId,
                        isPlaying = false,
                        currentPositionMs = 0,
                        durationMs = duration.takeIf { it > 0 } ?: (fallbackDurationSec * 1000)
                    )
                }
                start()
            }

            player = mediaPlayer
            val totalDurationMs = mediaPlayer.duration.takeIf { it > 0 }
                ?: (fallbackDurationSec.coerceAtLeast(1) * 1000)
            _playbackState.value = VoicePlaybackState(
                messageId = messageId,
                isPlaying = true,
                currentPositionMs = 0,
                durationMs = totalDurationMs
            )
            Result.success(Unit)
        } catch (e: Exception) {
            stop()
            Result.failure(e)
        }
    }

    fun refreshProgress() {
        val activePlayer = player ?: return
        val current = _playbackState.value
        if (!current.isPlaying) return
        try {
            if (activePlayer.isPlaying) {
                _playbackState.value = current.copy(
                    currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0),
                    durationMs = activePlayer.duration.takeIf { it > 0 } ?: current.durationMs
                )
            }
        } catch (_: Exception) {
        }
    }

    fun stop() {
        val activePlayer = player
        player = null
        if (activePlayer != null) {
            try {
                if (activePlayer.isPlaying) {
                    activePlayer.stop()
                }
            } catch (_: Exception) {
            }
            try {
                activePlayer.reset()
                activePlayer.release()
            } catch (_: Exception) {
            }
        }
        _playbackState.value = VoicePlaybackState()
    }

    fun release() {
        stop()
    }
}
