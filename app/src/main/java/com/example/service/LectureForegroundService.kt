package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TAG = "LectureFgService"
private const val CHANNEL_ID = "lecture_recording_channel"
private const val NOTIFICATION_ID = 2001

private const val SAMPLE_RATE = 16000
private const val CHUNK_DURATION_MS = 8_000L

class LectureForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var controller: LectureSessionController

    private var recordingJob: Job? = null
    private var timerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val isRecordingFlag = AtomicBoolean(false)
    private val isPausedFlag = AtomicBoolean(false)

    private var activeLectureId: Long = -1L
    private var accumulatedElapsedMs: Long = 0L
    private var activeSegmentStartRealtime: Long = 0L
    private var chunkSequence: Int = 0

    override fun onCreate() {
        super.onCreate()
        controller = LectureSessionController.getInstance(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startLectureRecording()
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_STOP -> stopAndSaveRecording()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startLectureRecording() {
        if (isRecordingFlag.get()) {
            if (isPausedFlag.get()) resumeRecording()
            return
        }

        val notification = buildNotification(isPaused = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                },
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireWakeLock()

        serviceScope.launch {
            val lecture = controller.createOrGetActiveLectureForRecording()
            activeLectureId = lecture.id
            accumulatedElapsedMs = lecture.durationMs
            chunkSequence = controller.repository.getChunks(lecture.id).size
            isPausedFlag.set(false)
            isRecordingFlag.set(true)
            activeSegmentStartRealtime = SystemClock.elapsedRealtime()
            controller.updateRecordingPhase(RecordingPhase.RECORDING, lecture.id, accumulatedElapsedMs)
            startTimerLoop()
            startAudioCaptureLoop(lecture.id, File(lecture.fullAudioPath))
        }
    }

    private fun pauseRecording() {
        if (!isRecordingFlag.get() || isPausedFlag.get()) return
        accumulatedElapsedMs += (SystemClock.elapsedRealtime() - activeSegmentStartRealtime).coerceAtLeast(0L)
        isPausedFlag.set(true)
        controller.updateRecordingPhase(RecordingPhase.PAUSED, activeLectureId, accumulatedElapsedMs)
        updateNotification(isPaused = true)
    }

    private fun resumeRecording() {
        if (!isRecordingFlag.get() || !isPausedFlag.get()) return
        activeSegmentStartRealtime = SystemClock.elapsedRealtime()
        isPausedFlag.set(false)
        controller.updateRecordingPhase(RecordingPhase.RECORDING, activeLectureId, accumulatedElapsedMs)
        updateNotification(isPaused = false)
    }

    private fun stopAndSaveRecording() {
        if (isRecordingFlag.get() && !isPausedFlag.get()) {
            accumulatedElapsedMs += (SystemClock.elapsedRealtime() - activeSegmentStartRealtime).coerceAtLeast(0L)
        }
        isRecordingFlag.set(false)
        isPausedFlag.set(false)
        timerJob?.cancel()
        recordingJob?.cancel()
        controller.updateRecordingPhase(
            RecordingPhase.IDLE,
            if (activeLectureId > 0L) activeLectureId else null,
            accumulatedElapsedMs,
        )
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive && isRecordingFlag.get()) {
                val total = if (isPausedFlag.get()) {
                    accumulatedElapsedMs
                } else {
                    accumulatedElapsedMs + (SystemClock.elapsedRealtime() - activeSegmentStartRealtime).coerceAtLeast(0L)
                }
                if (isPausedFlag.get()) {
                    controller.updateLiveAudioMetrics(total, 0f)
                }
                delay(250L)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCaptureLoop(lectureId: Long, fullAudioFile: File) {
        recordingJob?.cancel()
        recordingJob = serviceScope.launch {
            val minBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBufferSize <= 0) {
                controller.reportError("تعذر تهيئة مسجل الصوت على هذا الجهاز.")
                stopAndSaveRecording()
                return@launch
            }

            val bufferSize = maxOf(minBufferSize * 2, SAMPLE_RATE / 2)
            val audioRecord = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create AudioRecord", e)
                controller.reportError("يرجى منح إذن الميكروفون لبدء تسجيل المحاضرة.")
                stopAndSaveRecording()
                return@launch
            }

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                controller.reportError("الميكروفون غير متاح حالياً أو مستخدم من تطبيق آخر.")
                stopAndSaveRecording()
                return@launch
            }

            var fullWriter: WavFileWriter? = null
            var chunkWriter: WavFileWriter? = null
            var chunkStartOffsetMs = accumulatedElapsedMs
            var chunkStartRealtime = SystemClock.elapsedRealtime()
            val pcmBuffer = ShortArray(2048)

            try {
                fullWriter = WavFileWriter(fullAudioFile, SAMPLE_RATE)
                val recordingsDir = controller.getRecordingsDir(lectureId)
                audioRecord.startRecording()

                while (isActive && isRecordingFlag.get()) {
                    if (isPausedFlag.get()) {
                        // Flush current chunk when paused so nothing is delayed
                        chunkWriter?.let { cw ->
                            cw.close()
                            val chunkDur = (SystemClock.elapsedRealtime() - chunkStartRealtime).coerceAtLeast(0L)
                            if (cw.dataBytesWritten > 32000L) {
                                controller.enqueueRecordedChunk(
                                    lectureId = lectureId,
                                    sequenceIndex = chunkSequence++,
                                    file = cw.file,
                                    startOffsetMs = chunkStartOffsetMs,
                                    durationMs = chunkDur,
                                )
                            } else {
                                cw.file.delete()
                            }
                            chunkWriter = null
                        }
                        delay(120L)
                        continue
                    }

                    if (chunkWriter == null) {
                        val seq = chunkSequence
                        val chunkFile = File(recordingsDir, "chunk_${lectureId}_${seq}.wav")
                        chunkWriter = WavFileWriter(chunkFile, SAMPLE_RATE)
                        chunkStartOffsetMs = accumulatedElapsedMs +
                            (SystemClock.elapsedRealtime() - activeSegmentStartRealtime).coerceAtLeast(0L)
                        chunkStartRealtime = SystemClock.elapsedRealtime()
                    }

                    val read = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                    if (read > 0) {
                        fullWriter.writePcm16(pcmBuffer, read)
                        chunkWriter?.writePcm16(pcmBuffer, read)

                        val rms = computeNormalizedAmplitude(pcmBuffer, read)
                        val elapsedNow = accumulatedElapsedMs +
                            (SystemClock.elapsedRealtime() - activeSegmentStartRealtime).coerceAtLeast(0L)
                        controller.updateLiveAudioMetrics(elapsedNow, rms)

                        val chunkElapsed = SystemClock.elapsedRealtime() - chunkStartRealtime
                        if (chunkElapsed >= CHUNK_DURATION_MS) {
                            val finished = chunkWriter
                            chunkWriter = null
                            if (finished != null) {
                                finished.close()
                                val seq = chunkSequence++
                                controller.enqueueRecordedChunk(
                                    lectureId = lectureId,
                                    sequenceIndex = seq,
                                    file = finished.file,
                                    startOffsetMs = chunkStartOffsetMs,
                                    durationMs = chunkElapsed,
                                )
                            }
                        }
                    } else if (read < 0) {
                        delay(40L)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during continuous audio capture", e)
                controller.reportError(e.localizedMessage ?: "حدث خطأ أثناء تسجيل الصوت.")
            } finally {
                // Always finalize the final partial chunk and full lecture WAV
                runCatching {
                    chunkWriter?.let { cw ->
                        cw.close()
                        val chunkDur = (SystemClock.elapsedRealtime() - chunkStartRealtime).coerceAtLeast(0L)
                        if (cw.dataBytesWritten > 16000L) {
                            serviceScope.launch {
                                controller.enqueueRecordedChunk(
                                    lectureId = lectureId,
                                    sequenceIndex = chunkSequence++,
                                    file = cw.file,
                                    startOffsetMs = chunkStartOffsetMs,
                                    durationMs = chunkDur,
                                )
                            }
                        } else {
                            cw.file.delete()
                        }
                    }
                }
                runCatching { fullWriter?.close() }
                runCatching {
                    if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        audioRecord.stop()
                    }
                    audioRecord.release()
                }
            }
        }
    }

    private fun computeNormalizedAmplitude(buffer: ShortArray, count: Int): Float {
        var sum = 0.0
        for (i in 0 until count) {
            val sample = buffer[i].toDouble() / Short.MAX_VALUE
            sum += sample * sample
        }
        val rms = sqrt(sum / count.coerceAtLeast(1))
        return (rms * 4.5).toFloat().coerceIn(0f, 1f)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(isPaused: Boolean): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val toggleIntent = Intent(this, LectureForegroundService::class.java).apply {
            action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        }
        val togglePending = PendingIntent.getService(
            this,
            1,
            toggleIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val stopIntent = Intent(this, LectureForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(
                getString(if (isPaused) R.string.notification_paused_title else R.string.notification_recording_title),
            )
            .setContentText(getString(R.string.notification_recording_text))
            .setContentIntent(openPending)
            .setOngoing(true)
            .setSilent(true)
            .addAction(
                if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                getString(if (isPaused) R.string.action_resume else R.string.action_pause),
                togglePending,
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_stop_save),
                stopPending,
            )
            .build()
    }

    private fun updateNotification(isPaused: Boolean) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(isPaused))
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LectureAI::RecordingWakeLock")
        }
        if (wakeLock?.isHeld != true) {
            wakeLock?.acquire(4 * 60 * 60 * 1000L) // max 4 hours continuous lecture
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    override fun onDestroy() {
        isRecordingFlag.set(false)
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.START_LECTURE"
        const val ACTION_PAUSE = "com.example.action.PAUSE_LECTURE"
        const val ACTION_RESUME = "com.example.action.RESUME_LECTURE"
        const val ACTION_STOP = "com.example.action.STOP_LECTURE"

        fun start(context: Context) {
            val intent = Intent(context, LectureForegroundService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pause(context: Context) {
            val intent = Intent(context, LectureForegroundService::class.java).apply { action = ACTION_PAUSE }
            context.startService(intent)
        }

        fun resume(context: Context) {
            val intent = Intent(context, LectureForegroundService::class.java).apply { action = ACTION_RESUME }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LectureForegroundService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
