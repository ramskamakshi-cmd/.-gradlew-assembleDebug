package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Translate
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.TranslationRepository
import com.example.data.ai.TranslationAiService
import com.example.firebase.configureAppCheck
import com.example.ui.EnglishSpeechHelper
import com.example.ui.TranslatorViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.authStateFlow
import com.example.ui.auth.signOut
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.TranslatorScreen
import com.example.ui.theme.LinguaTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import java.io.File

private enum class AppTab {
    Translate,
    Phrasebook
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            val systemDark = isSystemInDarkTheme()
            var isDarkTheme by rememberSaveable { mutableStateOf(systemDark) }
            LinguaTheme(darkTheme = isDarkTheme) {
                AppContent(
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = { isDarkTheme = !isDarkTheme }
                )
            }
        }
    }
}

@Composable
private fun AppContent(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = {},
                onUnauthenticated = {}
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            LinguaAuthenticatedApp(
                currentUser = user,
                isDarkTheme = isDarkTheme,
                onToggleTheme = onToggleTheme,
                onSignOutClick = {
                    signOut(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@Composable
private fun LinguaAuthenticatedApp(
    currentUser: FirebaseUser,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSignOutClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val currentUserId = currentUser.uid
    val viewModel: TranslatorViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repository = TranslationRepository(
                    db = db,
                    aiService = TranslationAiService()
                )
                TranslatorViewModel(
                    repository = repository,
                    currentUserId = currentUserId
                )
            }
        }
    )

    val speechHelper = remember(context) { EnglishSpeechHelper(context) }
    DisposableEffect(speechHelper) {
        onDispose { speechHelper.shutdown() }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val selectedTone by viewModel.selectedTone.collectAsStateWithLifecycle()
    val selectedImage by viewModel.selectedImage.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val historyUiState by viewModel.historyUiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.historySearchQuery.collectAsStateWithLifecycle()
    val savedOnly by viewModel.savedOnlyFilter.collectAsStateWithLifecycle()
    val isSpeaking by speechHelper.isSpeaking.collectAsStateWithLifecycle()
    val activeUtteranceId by speechHelper.activeUtteranceId.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AppTab.Translate) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    BackHandler(enabled = currentTab != AppTab.Translate) {
        currentTab = AppTab.Translate
    }

    val msgImageFailed = stringResource(R.string.msg_image_failed)
    val msgVoiceUnavailable = stringResource(R.string.msg_voice_unavailable)
    val msgTtsUnavailable = stringResource(R.string.msg_tts_unavailable)
    val msgCopied = stringResource(R.string.msg_copied)
    val msgClipboardEmpty = stringResource(R.string.msg_clipboard_empty)
    val voicePrompt = stringResource(R.string.voice_prompt)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val bitmap = decodeSampledBitmapFromUri(context, uri)
            if (bitmap != null) {
                viewModel.setImageForTranslation(bitmap)
            } else {
                scope.launch { snackbarHostState.showSnackbar(msgImageFailed) }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            val bitmap = decodeSampledBitmapFromUri(context, uri)
            if (bitmap != null) {
                viewModel.setImageForTranslation(bitmap)
            } else {
                scope.launch { snackbarHostState.showSnackbar(msgImageFailed) }
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) {
                viewModel.applyVoiceInput(spoken)
            }
        }
    }

    fun launchCameraCapture() {
        try {
            val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
            val imageFile = File(capturesDir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                imageFile
            )
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } catch (_: Exception) {
            scope.launch { snackbarHostState.showSnackbar(msgImageFailed) }
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
        }
        val canHandle = intent.resolveActivity(context.packageManager) != null
        if (canHandle) {
            voiceLauncher.launch(intent)
        } else {
            scope.launch { snackbarHostState.showSnackbar(msgVoiceUnavailable) }
        }
    }

    fun copyEnglishToClipboard(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("English Translation", text))
        scope.launch { snackbarHostState.showSnackbar(msgCopied) }
    }

    fun pasteFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!pasted.isNullOrBlank()) {
            viewModel.onInputTextChanged(pasted)
        } else {
            scope.launch { snackbarHostState.showSnackbar(msgClipboardEmpty) }
        }
    }

    fun shareEnglish(text: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(shareIntent, null))
    }

    fun toggleSpeak(text: String, tag: String) {
        if (isSpeaking && activeUtteranceId == tag) {
            speechHelper.stop()
        } else {
            val started = speechHelper.speak(text, tag)
            if (!started) {
                scope.launch { snackbarHostState.showSnackbar(msgTtsUnavailable) }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationBarItem(
                            selected = currentTab == AppTab.Translate,
                            onClick = { currentTab = AppTab.Translate },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.Translate) {
                                        Icons.Rounded.Translate
                                    } else {
                                        Icons.Outlined.Translate
                                    },
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(R.string.nav_translate)) },
                            modifier = Modifier.testTag("nav_translate")
                        )
                        NavigationBarItem(
                            selected = currentTab == AppTab.Phrasebook,
                            onClick = { currentTab = AppTab.Phrasebook },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.Phrasebook) {
                                        Icons.Rounded.Bookmarks
                                    } else {
                                        Icons.Outlined.Bookmarks
                                    },
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(R.string.nav_history)) },
                            modifier = Modifier.testTag("nav_history")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationRailItem(
                            selected = currentTab == AppTab.Translate,
                            onClick = { currentTab = AppTab.Translate },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.Translate) {
                                        Icons.Rounded.Translate
                                    } else {
                                        Icons.Outlined.Translate
                                    },
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(R.string.nav_translate)) },
                            modifier = Modifier.testTag("nav_translate")
                        )
                        NavigationRailItem(
                            selected = currentTab == AppTab.Phrasebook,
                            onClick = { currentTab = AppTab.Phrasebook },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.Phrasebook) {
                                        Icons.Rounded.Bookmarks
                                    } else {
                                        Icons.Outlined.Bookmarks
                                    },
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(R.string.nav_history)) },
                            modifier = Modifier.testTag("nav_history")
                        )
                    }
                }

                when (currentTab) {
                    AppTab.Translate -> {
                        TranslatorScreen(
                            isDarkTheme = isDarkTheme,
                            onToggleTheme = onToggleTheme,
                            userDisplayName = currentUser.displayName,
                            userEmail = currentUser.email,
                            inputText = inputText,
                            selectedTone = selectedTone,
                            selectedImage = selectedImage,
                            uiState = uiState,
                            isSpeaking = isSpeaking && activeUtteranceId == "translator_main",
                            onInputChange = viewModel::onInputTextChanged,
                            onSelectTone = viewModel::selectTone,
                            onTranslateClick = viewModel::translateCurrentInput,
                            onPasteClick = ::pasteFromClipboard,
                            onClearClick = {
                                speechHelper.stop()
                                viewModel.clearAllInput()
                            },
                            onVoiceClick = ::launchVoiceInput,
                            onPhotoClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            },
                            onCameraClick = ::launchCameraCapture,
                            onRemoveImageClick = viewModel::clearSelectedImage,
                            onQuickPhraseClick = viewModel::applyQuickPhrase,
                            onSpeakToggle = { text -> toggleSpeak(text, "translator_main") },
                            onCopyClick = ::copyEnglishToClipboard,
                            onShareClick = ::shareEnglish,
                            onBookmarkClick = viewModel::toggleCurrentSaved,
                            onRetryClick = viewModel::translateCurrentInput,
                            onSignOutClick = {
                                speechHelper.stop()
                                onSignOutClick()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    AppTab.Phrasebook -> {
                        HistoryScreen(
                            historyUiState = historyUiState,
                            searchQuery = searchQuery,
                            savedOnly = savedOnly,
                            isSpeaking = isSpeaking,
                            activeUtteranceId = activeUtteranceId,
                            onSearchQueryChange = viewModel::onSearchQueryChanged,
                            onSavedOnlyChange = viewModel::setSavedOnlyFilter,
                            onClearUnsavedClick = viewModel::clearUnsavedHistory,
                            onItemClick = { item ->
                                viewModel.loadHistoryItemIntoTranslator(item)
                                currentTab = AppTab.Translate
                            },
                            onToggleSaved = viewModel::toggleHistoryItemSaved,
                            onSpeakClick = { item ->
                                toggleSpeak(item.englishTranslation, "history_${item.id}")
                            },
                            onCopyClick = ::copyEnglishToClipboard,
                            onDeleteClick = viewModel::deleteHistoryItem,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

private fun decodeSampledBitmapFromUri(
    context: Context,
    uri: Uri,
    maxDimension: Int = 1600
): Bitmap? {
    return try {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }
        val rawW = boundsOptions.outWidth
        val rawH = boundsOptions.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (rawW / sampleSize > maxDimension || rawH / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        }
    } catch (_: Exception) {
        null
    }
}
