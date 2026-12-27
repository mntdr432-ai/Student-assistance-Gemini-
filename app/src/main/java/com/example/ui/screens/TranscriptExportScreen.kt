package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AudioChunkEntity
import com.example.data.local.ChunkStatus
import com.example.data.local.LectureEntity
import com.example.data.local.QuestionAnswerEntity
import com.example.ui.theme.StatusRecordingRed
import com.example.ui.theme.StatusSuccessGreen
import com.example.ui.theme.StatusSuccessGreenBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TranscriptExportScreen(
    activeLecture: LectureEntity?,
    chunks: List<AudioChunkEntity>,
    qas: List<QuestionAnswerEntity>,
    isPolishing: Boolean,
    onSaveDetails: (Long, String, String, String) -> Unit,
    onPolishWithAi: (Long, String, (String) -> Unit) -> Unit,
    onExportWord: (Long, String, String, String) -> Unit,
    onShareWord: (Long, String, String, String) -> Unit,
    onRetryFailedChunks: (Long) -> Unit,
    onRetrySingleChunk: (Long, Long) -> Unit,
) {
    if (activeLecture == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Subtitles,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = "لا توجد محاضرة محددة حالياً",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "ابدأ محاضرة ذكية من الشاشة الرئيسية أو اختر محاضرة من السجل لمراجعة التفريغ النصي وتصديره إلى Word DOCX.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var titleText by remember(activeLecture.id) { mutableStateOf(activeLecture.title) }
    var subjectText by remember(activeLecture.id) { mutableStateOf(activeLecture.subject) }
    var transcriptText by remember(activeLecture.id) { mutableStateOf(activeLecture.fullTranscript) }
    var isEditingDirty by remember(activeLecture.id) { mutableStateOf(false) }
    var subTabIndex by rememberSaveable { mutableIntStateOf(0) }

    // Keep transcript live-updated when new chunks finish transcribing unless user has unsaved edits
    LaunchedEffect(activeLecture.fullTranscript) {
        if (!isEditingDirty && activeLecture.fullTranscript != transcriptText) {
            transcriptText = activeLecture.fullTranscript
        }
    }

    val formattedDate = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        .format(Date(activeLecture.startedAt))
    val failedCount = chunks.count { it.status == ChunkStatus.FAILED }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "التفريغ النصي وتصدير Word",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "$formattedDate • ${formatElapsedTime(activeLecture.durationMs)} • ${qas.size} سؤال مكتشف",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Export to Word DOCX Card (Prominent action!)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Column {
                            Text(
                                text = "تحويل المحاضرة إلى ملف Word (DOCX)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = "يشمل التفريغ النصي المرتّب وجميع أسئلة المحاضر وإجاباتها مع المصادر (يعمل دون إنترنت).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                onExportWord(activeLecture.id, titleText, subjectText, transcriptText)
                                isEditingDirty = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_docx_button"),
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = stringResource(R.string.cd_export_docx), modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("حفظ كملف Word")
                        }
                        OutlinedButton(
                            onClick = {
                                onShareWord(activeLecture.id, titleText, subjectText, transcriptText)
                                isEditingDirty = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("share_docx_button"),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("مشاركة")
                        }
                    }
                }
            }
        }

        // Sub-tabs: Transcript Editor vs Audio Chunks Queue
        item {
            TabRow(
                selectedTabIndex = subTabIndex,
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Tab(
                    selected = subTabIndex == 0,
                    onClick = { subTabIndex = 0 },
                    text = { Text("نص المحاضرة") },
                )
                Tab(
                    selected = subTabIndex == 1,
                    onClick = { subTabIndex = 1 },
                    text = { Text("المقاطع الصوتية (${chunks.size})") },
                )
            }
        }

        if (subTabIndex == 0) {
            item {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = {
                        titleText = it
                        isEditingDirty = true
                    },
                    label = { Text("عنوان المحاضرة") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = subjectText,
                    onValueChange = {
                        subjectText = it
                        isEditingDirty = true
                    },
                    label = { Text("اسم المادة (اختياري)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = transcriptText,
                    onValueChange = {
                        transcriptText = it
                        isEditingDirty = true
                    },
                    label = { Text("التفريغ النصي (قابل للتعديل قبل التصدير)") },
                    placeholder = { Text("سيظهر هنا تفريغ الصوت العربي تلقائياً عند معالجة المقاطع الصوتية...") },
                    minLines = 8,
                    maxLines = 22,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transcript_editor_input"),
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            onSaveDetails(activeLecture.id, titleText, subjectText, transcriptText)
                            isEditingDirty = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_transcript_button"),
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_save_changes))
                    }
                    FilledTonalButton(
                        onClick = {
                            onPolishWithAi(activeLecture.id, transcriptText) { updated ->
                                transcriptText = updated
                                isEditingDirty = false
                            }
                        },
                        enabled = transcriptText.isNotBlank() && !isPolishing,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isPolishing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تنظيم الفقرات")
                    }
                }
            }
        } else {
            if (failedCount > 0) {
                item {
                    FilledTonalButton(
                        onClick = { onRetryFailedChunks(activeLecture.id) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إعادة معالجة جميع المقاطع الفاشلة ($failedCount)")
                    }
                }
            }
            if (chunks.isEmpty()) {
                item {
                    Text(
                        text = "لا توجد مقاطع صوتية مسجلة لهذه المحاضرة بعد.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            } else {
                items(chunks, key = { it.id }) { chunk ->
                    ChunkItemCard(
                        chunk = chunk,
                        onRetry = { onRetrySingleChunk(chunk.id, activeLecture.id) },
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun ChunkItemCard(
    chunk: AudioChunkEntity,
    onRetry: () -> Unit,
) {
    val (statusLabel, statusColor, icon) = when (chunk.status) {
        ChunkStatus.DONE -> Triple("تم التفريغ", StatusSuccessGreen, Icons.Rounded.CheckCircle)
        ChunkStatus.PROCESSING -> Triple("جارٍ التحليل...", MaterialTheme.colorScheme.primary, Icons.Rounded.HourglassTop)
        ChunkStatus.PENDING -> Triple("في الانتظار", MaterialTheme.colorScheme.secondary, Icons.Rounded.HourglassTop)
        else -> Triple("فشل • محفوظ للإعادة", StatusRecordingRed, Icons.Rounded.ErrorOutline)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(icon, contentDescription = null, tint = statusColor, modifier = Modifier.size(18.dp))
                    Text(
                        text = "مقطع #${chunk.sequenceIndex + 1} • ${formatElapsedTime(chunk.startOffsetMs)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (chunk.status == ChunkStatus.DONE) StatusSuccessGreenBg else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (chunk.transcriptText.isNotBlank()) {
                Text(
                    text = chunk.transcriptText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!chunk.errorMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = chunk.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusRecordingRed,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRetry) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_retry_chunk),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
