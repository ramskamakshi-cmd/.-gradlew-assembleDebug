package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.TranslationTone
import com.example.ui.QuickPhrase
import com.example.ui.TranslationUiState
import com.example.ui.components.EnglishResultCard
import com.example.ui.components.QuickTryPhrasesSection
import com.example.ui.components.SourceInputCard
import com.example.ui.components.ToneSelectorBar
import com.example.ui.components.TranslatingPlaceholderCard
import com.example.ui.components.TranslationErrorCard

@Composable
fun TranslatorScreen(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    userDisplayName: String?,
    userEmail: String?,
    inputText: String,
    selectedTone: TranslationTone,
    selectedImage: Bitmap?,
    uiState: TranslationUiState,
    isSpeaking: Boolean,
    onInputChange: (String) -> Unit,
    onSelectTone: (TranslationTone) -> Unit,
    onTranslateClick: () -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onPhotoClick: () -> Unit,
    onCameraClick: () -> Unit,
    onRemoveImageClick: () -> Unit,
    onQuickPhraseClick: (QuickPhrase) -> Unit,
    onSpeakToggle: (String) -> Unit,
    onCopyClick: (String) -> Unit,
    onShareClick: (String) -> Unit,
    onBookmarkClick: () -> Unit,
    onRetryClick: () -> Unit,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainerColor = MaterialTheme.colorScheme.primaryContainer
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val tertiaryContainerColor = MaterialTheme.colorScheme.tertiaryContainer

    val heroGradient = if (isDarkTheme) {
        Brush.linearGradient(
            colors = listOf(
                primaryContainerColor,
                primaryContainerColor.copy(alpha = 0.92f),
                tertiaryContainerColor
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                primaryColor,
                primaryColor.copy(alpha = 0.88f),
                tertiaryColor.copy(alpha = 0.86f)
            )
        )
    }
    val heroContentColor = if (isDarkTheme) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimary
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isWideLayout = maxWidth >= 840.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Sweeping Vibrant Hero Header Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                    .background(heroGradient)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    secondaryColor.copy(alpha = 0.42f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.9f, size.height * 0.25f),
                                radius = size.minDimension * 0.85f
                            ),
                            center = Offset(size.width * 0.9f, size.height * 0.25f),
                            radius = size.minDimension * 0.85f
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.09f),
                            radius = size.minDimension * 0.52f,
                            center = Offset(size.width * 0.1f, size.height * 0.9f)
                        )
                    }
                    .padding(horizontal = 20.dp)
                    .padding(top = 18.dp, bottom = 42.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = if (isWideLayout) 1120.dp else 640.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TranslatorHeader(
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = onToggleTheme,
                        heroContentColor = heroContentColor,
                        userDisplayName = userDisplayName,
                        userEmail = userEmail,
                        onSignOutClick = onSignOutClick
                    )

                    ToneSelectorBar(
                        selectedTone = selectedTone,
                        onSelectTone = onSelectTone
                    )
                }
            }

            // Layered Overlapping Workspace Cards
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isWideLayout) 1120.dp else 640.dp)
                    .offset(y = (-24).dp)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isWideLayout) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            SourceInputCard(
                                inputText = inputText,
                                selectedImage = selectedImage,
                                isTranslating = uiState is TranslationUiState.Translating,
                                onInputChange = onInputChange,
                                onTranslateClick = onTranslateClick,
                                onPasteClick = onPasteClick,
                                onClearClick = onClearClick,
                                onVoiceClick = onVoiceClick,
                                onPhotoClick = onPhotoClick,
                                onCameraClick = onCameraClick,
                                onRemoveImageClick = onRemoveImageClick
                            )
                            if (uiState is TranslationUiState.Idle) {
                                QuickTryPhrasesSection(onPhraseClick = onQuickPhraseClick)
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            TranslationOutputArea(
                                uiState = uiState,
                                isSpeaking = isSpeaking,
                                onSpeakToggle = onSpeakToggle,
                                onCopyClick = onCopyClick,
                                onShareClick = onShareClick,
                                onBookmarkClick = onBookmarkClick,
                                onRetryClick = onRetryClick,
                                showEmptyPrompt = true
                            )
                        }
                    }
                } else {
                    SourceInputCard(
                        inputText = inputText,
                        selectedImage = selectedImage,
                        isTranslating = uiState is TranslationUiState.Translating,
                        onInputChange = onInputChange,
                        onTranslateClick = onTranslateClick,
                        onPasteClick = onPasteClick,
                        onClearClick = onClearClick,
                        onVoiceClick = onVoiceClick,
                        onPhotoClick = onPhotoClick,
                        onCameraClick = onCameraClick,
                        onRemoveImageClick = onRemoveImageClick
                    )

                    TranslationOutputArea(
                        uiState = uiState,
                        isSpeaking = isSpeaking,
                        onSpeakToggle = onSpeakToggle,
                        onCopyClick = onCopyClick,
                        onShareClick = onShareClick,
                        onBookmarkClick = onBookmarkClick,
                        onRetryClick = onRetryClick,
                        showEmptyPrompt = false
                    )

                    if (uiState is TranslationUiState.Idle) {
                        QuickTryPhrasesSection(onPhraseClick = onQuickPhraseClick)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TranslatorHeader(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    heroContentColor: Color,
    userDisplayName: String?,
    userEmail: String?,
    onSignOutClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val initial = userDisplayName?.firstOrNull()?.uppercaseChar()?.toString()
        ?: userEmail?.firstOrNull()?.uppercaseChar()?.toString()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = heroContentColor.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, heroContentColor.copy(alpha = 0.4f)),
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Translate,
                    contentDescription = null,
                    tint = heroContentColor,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = heroContentColor
                )
                Text(
                    text = stringResource(R.string.tagline_any_to_english),
                    style = MaterialTheme.typography.labelSmall,
                    color = heroContentColor.copy(alpha = 0.88f)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = heroContentColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, heroContentColor.copy(alpha = 0.35f)),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("theme_toggle_button")
            ) {
                IconButton(onClick = onToggleTheme) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = stringResource(R.string.cd_toggle_theme),
                        tint = heroContentColor
                    )
                }
            }

            Box {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondary,
                    border = BorderStroke(1.5.dp, heroContentColor.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("account_menu_button")
                        .clip(CircleShape)
                        .clickable { menuExpanded = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (initial != null) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = stringResource(R.string.cd_account_menu),
                                tint = MaterialTheme.colorScheme.onSecondary
                            )
                        }
                    }
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (!userDisplayName.isNullOrBlank() || !userEmail.isNullOrBlank()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (!userDisplayName.isNullOrBlank()) {
                                Text(
                                    text = userDisplayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!userEmail.isNullOrBlank()) {
                                Text(
                                    text = userEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_sign_out)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onSignOutClick()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("sign_out_menu_item")
                    )
                }
            }
        }
    }
}

@Composable
private fun TranslationOutputArea(
    uiState: TranslationUiState,
    isSpeaking: Boolean,
    onSpeakToggle: (String) -> Unit,
    onCopyClick: (String) -> Unit,
    onShareClick: (String) -> Unit,
    onBookmarkClick: () -> Unit,
    onRetryClick: () -> Unit,
    showEmptyPrompt: Boolean
) {
    when (uiState) {
        is TranslationUiState.Idle -> {
            if (showEmptyPrompt) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.target_card_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Your English translation, pronunciation guide, and cultural nuance will appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        is TranslationUiState.Translating -> {
            TranslatingPlaceholderCard(
                receivedChars = uiState.receivedChars,
                partialEnglish = uiState.partialEnglish
            )
        }

        is TranslationUiState.Error -> {
            TranslationErrorCard(
                message = uiState.message,
                onRetry = onRetryClick
            )
        }

        is TranslationUiState.Success -> {
            EnglishResultCard(
                result = uiState.result,
                isSaved = uiState.isSaved,
                canSave = uiState.historyId.isNotBlank(),
                isSpeaking = isSpeaking,
                onSpeakToggle = { onSpeakToggle(uiState.result.englishTranslation) },
                onCopyClick = { onCopyClick(uiState.result.englishTranslation) },
                onShareClick = { onShareClick(uiState.result.englishTranslation) },
                onBookmarkClick = onBookmarkClick
            )
        }
    }
}
