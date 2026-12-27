package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.AppTab
import com.example.ui.LectureViewModel
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.TranscriptExportScreen
import com.example.ui.theme.LectureAITheme

private data class NavItem(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val NAV_ITEMS = listOf(
    NavItem(AppTab.HOME, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    NavItem(AppTab.LIBRARY, R.string.nav_library, Icons.Rounded.LibraryBooks, Icons.Outlined.LibraryBooks),
    NavItem(AppTab.TRANSCRIPT, R.string.nav_transcript, Icons.Rounded.Subtitles, Icons.Outlined.Subtitles),
    NavItem(AppTab.HISTORY, R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            LectureAITheme {
                LectureAiRoot()
            }
        }
    }
}

@Composable
private fun LectureAiRoot(viewModel: LectureViewModel = viewModel()) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val runtimeState by viewModel.runtimeState.collectAsStateWithLifecycle()
    val activeLecture by viewModel.activeLecture.collectAsStateWithLifecycle()
    val chunks by viewModel.activeChunks.collectAsStateWithLifecycle()
    val qas by viewModel.activeQAs.collectAsStateWithLifecycle()
    val allLectures by viewModel.allLectures.collectAsStateWithLifecycle()
    val allDocuments by viewModel.allDocuments.collectAsStateWithLifecycle()
    val indexedPageCount by viewModel.indexedPageCount.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val isIndexing by viewModel.isIndexingDocument.collectAsStateWithLifecycle()
    val searchQuery by viewModel.librarySearchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.librarySearchResults.collectAsStateWithLifecycle()
    val consentDismissed by viewModel.consentDismissed.collectAsStateWithLifecycle()

    // Pending export draft when SAF CreateDocument returns
    var pendingExport by remember { mutableStateOf<ExportDraft?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            viewModel.startSmartLecture()
        } else {
            viewModel.showFeedback("إذن الميكروفون مطلوب لتسجيل المحاضرة الصوتية.")
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importStudyDocument(uri)
        }
    }

    val createDocxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        ),
    ) { uri ->
        val draft = pendingExport
        pendingExport = null
        if (uri != null && draft != null) {
            viewModel.exportLectureToDocxUri(
                targetUri = uri,
                lectureId = draft.lectureId,
                currentTitle = draft.title,
                currentSubject = draft.subject,
                currentTranscript = draft.transcript,
            )
        }
    }

    fun requestMicAndStart() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            viewModel.startSmartLecture()
        } else {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
        }
    }

    LaunchedEffect(feedbackMessage) {
        feedbackMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    // Back button returns to Home from secondary tabs
    BackHandler(enabled = selectedTab != AppTab.HOME) {
        viewModel.selectTab(AppTab.HOME)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        NAV_ITEMS.forEach { item ->
                            val isSelected = selectedTab == item.tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        NAV_ITEMS.forEach { item ->
                            val isSelected = selectedTab == item.tab
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(modifier = Modifier.widthIn(max = 720.dp)) {
                        when (selectedTab) {
                            AppTab.HOME -> HomeScreen(
                                runtimeState = runtimeState,
                                activeLecture = activeLecture,
                                chunks = chunks,
                                qas = qas,
                                documentCount = allDocuments.size,
                                indexedPageCount = indexedPageCount,
                                isOnline = isOnline,
                                consentDismissed = consentDismissed,
                                onDismissConsent = viewModel::dismissConsentBanner,
                                onStartSmartLecture = ::requestMicAndStart,
                                onTogglePauseResume = viewModel::togglePauseResume,
                                onStopAndSave = viewModel::stopAndSaveLecture,
                                onAskQuestion = viewModel::submitQuestion,
                                onSelectQa = viewModel::selectQaForBox,
                                onReanswerWithAi = viewModel::reanswerWithAi,
                                onRetryFailedChunks = viewModel::retryFailedChunks,
                                onClearError = viewModel::clearSessionError,
                                onNavigate = viewModel::selectTab,
                            )

                            AppTab.LIBRARY -> LibraryScreen(
                                documents = allDocuments,
                                indexedPageCount = indexedPageCount,
                                isIndexing = isIndexing,
                                searchQuery = searchQuery,
                                searchResults = searchResults,
                                onSearchQueryChange = viewModel::searchLibrary,
                                onAddDocumentClick = {
                                    openDocumentLauncher.launch(
                                        arrayOf(
                                            "application/pdf",
                                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        ),
                                    )
                                },
                                onDeleteDocument = viewModel::deleteStudyDocument,
                            )

                            AppTab.TRANSCRIPT -> TranscriptExportScreen(
                                activeLecture = activeLecture,
                                chunks = chunks,
                                qas = qas,
                                isPolishing = runtimeState.isPolishingTranscript,
                                onSaveDetails = viewModel::saveLectureDetails,
                                onPolishWithAi = viewModel::polishTranscriptWithAi,
                                onExportWord = { id, title, subject, transcript ->
                                    pendingExport = ExportDraft(id, title, subject, transcript)
                                    val suggestedName = title
                                        .replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "")
                                        .trim()
                                        .ifBlank { "محاضرة_$id" } + ".docx"
                                    createDocxLauncher.launch(suggestedName)
                                },
                                onShareWord = viewModel::shareLectureAsDocx,
                                onRetryFailedChunks = viewModel::retryFailedChunks,
                                onRetrySingleChunk = viewModel::retrySingleChunk,
                            )

                            AppTab.HISTORY -> HistoryScreen(
                                lectures = allLectures,
                                activeLectureId = runtimeState.activeLectureId,
                                onOpenLecture = viewModel::selectLecture,
                                onDeleteLecture = viewModel::deleteLecture,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ExportDraft(
    val lectureId: Long,
    val title: String,
    val subject: String,
    val transcript: String,
)
