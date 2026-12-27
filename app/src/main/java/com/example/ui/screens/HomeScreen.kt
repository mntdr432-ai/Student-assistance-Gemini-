package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AnswerSourceType
import com.example.data.local.AudioChunkEntity
import com.example.data.local.ChunkStatus
import com.example.data.local.LectureEntity
import com.example.data.local.QuestionAnswerEntity
import com.example.service.LiveAnswerBoxState
import com.example.service.RecordingPhase
import com.example.service.SessionRuntimeState
import com.example.ui.AppTab
import com.example.ui.theme.AmberLight
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.StatusRecordingRed
import com.example.ui.theme.StatusSuccessGreen
import com.example.ui.theme.StatusSuccessGreenBg
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun HomeScreen(
    runtimeState: SessionRuntimeState,
    activeLecture: LectureEntity?,
    chunks: List<AudioChunkEntity>,
    qas: List<QuestionAnswerEntity>,
    documentCount: Int,
    indexedPageCount: Int,
    isOnline: Boolean,
    consentDismissed: Boolean,
    onDismissConsent: () -> Unit,
    onStartSmartLecture: () -> Unit,
    onTogglePauseResume: () -> Unit,
    onStopAndSave: () -> Unit,
    onAskQuestion: (String) -> Unit,
    onSelectQa: (QuestionAnswerEntity) -> Unit,
    onReanswerWithAi: (QuestionAnswerEntity) -> Unit,
    onRetryFailedChunks: (Long) -> Unit,
    onClearError: () -> Unit,
    onNavigate: (AppTab) -> Unit,
) {
    var manualQuestion by rememberSaveable { mutableStateOf("") }

    val doneChunks = chunks.count { it.status == ChunkStatus.DONE }
    val pendingChunks = chunks.count { it.status == ChunkStatus.PENDING || it.status == ChunkStatus.PROCESSING }
    val failedChunks = chunks.count { it.status == ChunkStatus.FAILED }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Brand Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_lecture_ai_logo_1798374155745),
                        contentDescription = stringResource(R.string.cd_app_logo),
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Online/Offline Chip
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isOnline) StatusSuccessGreenBg else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = if (isOnline) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = if (isOnline) StatusSuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(if (isOnline) R.string.status_online else R.string.status_offline),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOnline) StatusSuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Consent & privacy banner
        item {
            AnimatedVisibility(visible = !consentDismissed && runtimeState.phase == RecordingPhase.IDLE) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PrivacyTip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "يرجى التأكد من موافقة المحاضر قبل تسجيل المحاضرة؛ تبقى جميع تسجيلاتك وملازمك محفوظة محلياً على جهازك.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissConsent) {
                            Text("حسناً")
                        }
                    }
                }
            }
        }

        // Hero Recording Card (Continuous Smart Lecture)
        item {
            SmartRecordingHeroCard(
                phase = runtimeState.phase,
                elapsedMs = runtimeState.elapsedMs,
                amplitude = runtimeState.amplitude,
                totalChunks = chunks.size,
                doneChunks = doneChunks,
                pendingChunks = pendingChunks,
                failedChunks = failedChunks,
                processingChunkIndex = runtimeState.processingChunkIndex,
                onStart = onStartSmartLecture,
                onTogglePause = onTogglePauseResume,
                onStop = onStopAndSave,
                onRetryFailed = {
                    activeLecture?.id?.let(onRetryFailedChunks)
                },
            )
        }

        // Session Error Banner (Transparent error reporting)
        if (!runtimeState.lastError.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = runtimeState.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearError) {
                            Text("إغلاق")
                        }
                    }
                }
            }
        }

        // Live Detected Question & Answer Box (Text-only!)
        item {
            LiveQuestionAnswerCard(
                state = runtimeState.liveAnswerBox,
                onRetryAi = {
                    val targetQa = qas.firstOrNull { it.id == runtimeState.liveAnswerBox.questionId }
                    if (targetQa != null) onReanswerWithAi(targetQa)
                },
            )
        }

        // Quick manual question box (works live WITHOUT stopping recording)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "اسأل سؤالاً مباشراً (دون إيقاف التسجيل)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = manualQuestion,
                            onValueChange = { manualQuestion = it },
                            placeholder = {
                                Text(
                                    "مثال: عرّف الذكاء أو ما الفرق بين التعلم والنضج؟",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_question_input"),
                        )
                        Button(
                            onClick = {
                                if (manualQuestion.isNotBlank()) {
                                    onAskQuestion(manualQuestion)
                                    manualQuestion = ""
                                }
                            },
                            enabled = manualQuestion.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                            modifier = Modifier.testTag("ask_question_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.action_ask_question),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // Quick Tools Grid
        item {
            Text(
                text = "أدوات المحاضرة",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickToolCard(
                        title = "مكتبتي",
                        subtitle = if (documentCount > 0) "$documentCount ملازم • $indexedPageCount صفحة" else "إضافة PDF وDOCX",
                        icon = Icons.Rounded.LibraryBooks,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tool_library_card"),
                        onClick = { onNavigate(AppTab.LIBRARY) },
                    )
                    QuickToolCard(
                        title = "التفريغ النصي",
                        subtitle = if (activeLecture?.fullTranscript.isNullOrBlank()) "نص المحاضرة" else "جاهز للمراجعة",
                        icon = Icons.Rounded.Subtitles,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tool_transcript_card"),
                        onClick = { onNavigate(AppTab.TRANSCRIPT) },
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickToolCard(
                        title = "تصدير Word",
                        subtitle = "حفظ بصيغة DOCX",
                        icon = Icons.Rounded.Description,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tool_export_word_card"),
                        onClick = { onNavigate(AppTab.TRANSCRIPT) },
                    )
                    QuickToolCard(
                        title = "المحاضرات السابقة",
                        subtitle = "السجل والحفظ المحلي",
                        icon = Icons.Rounded.History,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tool_history_card"),
                        onClick = { onNavigate(AppTab.HISTORY) },
                    )
                }
            }
        }

        // Previous Q&As in this lecture
        if (qas.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "سجل أسئلة هذه المحاضرة (${qas.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            items(qas, key = { it.id }) { qa ->
                QaHistoryItemCard(qa = qa, onClick = { onSelectQa(qa) })
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun SmartRecordingHeroCard(
    phase: RecordingPhase,
    elapsedMs: Long,
    amplitude: Float,
    totalChunks: Int,
    doneChunks: Int,
    pendingChunks: Int,
    failedChunks: Int,
    processingChunkIndex: Int?,
    onStart: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onRetryFailed: () -> Unit,
) {
    val isRecording = phase == RecordingPhase.RECORDING
    val isPaused = phase == RecordingPhase.PAUSED

    val statusText = when (phase) {
        RecordingPhase.IDLE -> stringResource(R.string.status_ready)
        RecordingPhase.RECORDING -> stringResource(R.string.status_recording)
        RecordingPhase.PAUSED -> stringResource(R.string.status_paused)
    }

    val statusDotColor = when (phase) {
        RecordingPhase.IDLE -> Color(0xFF7DD3C7)
        RecordingPhase.RECORDING -> StatusRecordingRed
        RecordingPhase.PAUSED -> AmberLight
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(EmeraldDeep, EmeraldPrimary, Color(0xFF0E6861)),
                ),
            )
            .padding(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Status Pill Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.14f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusDotColor),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                }

                if (processingChunkIndex != null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = AmberLight.copy(alpha = 0.22f),
                    ) {
                        Text(
                            text = "تحليل مقطع #${processingChunkIndex + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberLight,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                } else {
                    Text(
                        text = "تسجيل مستمر • تحليل تلقائي",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
            }

            // Live Timer
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = formatElapsedTime(elapsedMs),
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    text = "مدة التسجيل",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }

            // Live Animated Audio Waveform
            LiveAudioWaveform(
                isActive = isRecording,
                amplitude = amplitude,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .semantics { contentDescription = "مؤشر مستوى الصوت المباشر" },
            )

            // Primary Action Controls
            if (phase == RecordingPhase.IDLE) {
                Button(
                    onClick = onStart,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmberLight,
                        contentColor = Color(0xFF1F1600),
                    ),
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 15.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("start_smart_lecture_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_record_button),
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_start_smart_lecture),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onTogglePause,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.18f),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pause_resume_button"),
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = stringResource(R.string.cd_pause_button),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(if (isPaused) R.string.action_resume else R.string.action_pause),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StatusRecordingRed,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stop_save_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.cd_stop_button),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_stop_save),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            // Chunk Queue Counters
            if (totalChunks > 0 || phase != RecordingPhase.IDLE) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChunkStatPill("المقاطع", totalChunks.toString(), Color.White)
                        ChunkStatPill("منجزة", doneChunks.toString(), Color(0xFF7DD3C7))
                        ChunkStatPill("انتظار", pendingChunks.toString(), AmberLight)
                        ChunkStatPill(
                            "فاشلة",
                            failedChunks.toString(),
                            if (failedChunks > 0) Color(0xFFFF9E9E) else Color.White.copy(alpha = 0.6f),
                        )
                    }
                }
            }

            if (failedChunks > 0) {
                TextButton(
                    onClick = onRetryFailed,
                    colors = ButtonDefaults.textButtonColors(contentColor = AmberLight),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("إعادة معالجة المقاطع الفاشلة ($failedChunks)")
                }
            }
        }
    }
}

@Composable
private fun ChunkStatPill(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.72f),
        )
    }
}

@Composable
private fun LiveAudioWaveform(
    isActive: Boolean,
    amplitude: Float,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave")
    val phaseShift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

    Canvas(modifier = modifier) {
        val barCount = 32
        val spacing = size.width / barCount
        val barWidth = (spacing * 0.5f).coerceAtLeast(3f)
        val centerY = size.height / 2f

        for (i in 0 until barCount) {
            val normalizedPos = i.toFloat() / barCount
            val envelope = sin(normalizedPos * Math.PI).toFloat()
            val dynamicWave = if (isActive) {
                val wobble = abs(sin(phaseShift + i * 0.55f))
                (0.18f + (amplitude.coerceAtLeast(0.12f) * wobble * 0.95f)) * envelope
            } else {
                0.10f + 0.08f * envelope
            }
            val barHeight = (dynamicWave * size.height).coerceIn(5f, size.height * 0.92f)
            val x = i * spacing + (spacing - barWidth) / 2f
            drawRoundRect(
                color = if (isActive) AmberLight.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.35f),
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
private fun LiveQuestionAnswerCard(
    state: LiveAnswerBoxState,
    onRetryAi: () -> Unit,
) {
    val isFromNotes = state.sourceType == AnswerSourceType.STUDY_NOTE
    val isFromAi = state.sourceType == AnswerSourceType.AI_ASSISTANT

    val badgeBg = when {
        isFromNotes -> StatusSuccessGreenBg
        isFromAi -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when {
        isFromNotes -> StatusSuccessGreen
        isFromAi -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val badgeLabel = when {
        isFromNotes -> "من الملزمة"
        isFromAi -> "مساعد الذكاء الاصطناعي • خارج الملزمة"
        else -> "بانتظار سؤال المحاضر"
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_answer_box"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + Source Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isFromNotes) Icons.Rounded.MenuBook else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (isFromNotes) StatusSuccessGreen else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "السؤال المكتشف والإجابة",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Source indicator pill
            Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            if (state.questionText.isBlank()) {
                Text(
                    text = "بانتظار سؤال المحاضر... عند اكتشاف أي سؤال تلقائياً أثناء المحاضرة سيظهر هنا مع الإجابة المكتوبة من الملزمة أولاً أو من مساعد الذكاء الاصطناعي.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // Detected question block
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "السؤال:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = state.questionText,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                // Loading state
                if (state.isLoading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = state.statusMessage ?: "جارٍ البحث وإعداد الإجابة...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Written Answer Box (NO TTS!)
                if (state.shortAnswer.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (state.isStreaming) "الإجابة (جارٍ الكتابة...):" else "الإجابة المختصرة:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = state.shortAnswer,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (state.detailedExplanation.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "شرح إضافي:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text = state.detailedExplanation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Study Note citation & supporting snippet
                if (isFromNotes && !state.sourceFileName.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StatusSuccessGreenBg.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "المصدر: ${state.sourceFileName}" + (state.pageNumber?.let { " • صفحة $it" } ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = StatusSuccessGreen,
                            )
                            if (!state.supportingSnippet.isNullOrBlank()) {
                                Text(
                                    text = "المقطع الداعم: «${state.supportingSnippet}»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            OutlinedButton(onClick = onRetryAi) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("إعادة المحاولة")
                            }
                        }
                    }
                } else if (state.sourceType == AnswerSourceType.UNANSWERED && !state.isLoading) {
                    if (!state.statusMessage.isNullOrBlank()) {
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = onRetryAi) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("الإجابة بمساعد الذكاء الاصطناعي")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickToolCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QaHistoryItemCard(
    qa: QuestionAnswerEntity,
    onClick: () -> Unit,
) {
    val isNote = qa.sourceType == AnswerSourceType.STUDY_NOTE
    val isAi = qa.sourceType == AnswerSourceType.AI_ASSISTANT
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isNote -> StatusSuccessGreenBg
                            isAi -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isNote) Icons.Rounded.MenuBook else Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (isNote) StatusSuccessGreen else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = qa.questionText,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (qa.shortAnswer.isNotBlank()) {
                    Text(
                        text = qa.shortAnswer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = when {
                        isNote -> "من الملزمة: ${qa.sourceFileName.orEmpty()}" + (qa.pageNumber?.let { " • ص $it" } ?: "")
                        isAi -> "مساعد الذكاء الاصطناعي (خارج الملزمة)"
                        else -> "بانتظار الإجابة"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isNote) StatusSuccessGreen else MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

fun formatElapsedTime(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}
