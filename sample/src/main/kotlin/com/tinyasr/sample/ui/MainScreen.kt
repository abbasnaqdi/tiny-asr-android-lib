package com.tinyasr.sample.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.RecognitionMode
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState
import com.tinyasr.sample.presentation.PreparationUi
import com.tinyasr.sample.presentation.TranscriptUi
import com.tinyasr.sample.presentation.UiError

@Composable
private fun AppIcon(
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Icon(icon, contentDescription, modifier = modifier, tint = color)
}

@Composable
fun MainScreen(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val darkTheme = LocalDarkTheme.current
    Surface(Modifier.fillMaxSize(), color = cs.background, contentColor = cs.onBackground) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp)
            ) {
                TopBar(actions, darkTheme)
                Spacer(Modifier.height(2.dp))
                LanguageRow(actions, state)
                AnimatedVisibility(state.preparation is PreparationUi.Preparing) {
                    val p = state.preparation as? PreparationUi.Preparing
                    if (p != null) PrepareRow(p)
                }
                AnimatedVisibility(state.language == Language.AUTO && state.detectedLanguage != null) {
                    state.detectedLanguage?.let { DetectedChip(it) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (state.transcript.isEmpty) {
                        if (state.recording) ListeningState() else EmptyState()
                    } else {
                        TranscriptArea(state, actions)
                    }
                }
                AnimatedVisibility(state.transcribingFile) { FileProgressRow(state.fileProgress) }
                state.error?.let { ErrorBanner(it, state, actions) }
                ActionDock(state, actions)
                Spacer(Modifier.height(10.dp))
            }
            if (state.languageSheetOpen) LanguageSheet(state, actions)
            if (state.settingsSheetOpen) SettingsSheet(state, actions)
        }
    }
}

@Composable
private fun TopBar(actions: MainActions, darkTheme: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 2.2.sp, fontWeight = FontWeight.SemiBold),
            color = cs.onBackground,
        )
        Spacer(Modifier.width(7.dp))
        Box(Modifier.size(7.dp).clip(CircleShape).background(cs.primary))
        Spacer(Modifier.weight(1f))
        ThemeToggleButton(actions, darkTheme)
        Spacer(Modifier.width(8.dp))
        RoundIconButton(
            icon = AppIcons.sliders(cs.onSurface),
            tint = cs.onSurface,
            contentDescription = stringResource(R.string.open_settings_desc),
            onClick = actions.onSettingsClick,
            tag = "settings_button",
        )
    }
}

@Composable
private fun RoundIconButton(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    onClick: () -> Unit,
    tag: String,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerHigh,
        contentColor = cs.onSurface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.size(40.dp).testTag(tag).semantics {
            this.contentDescription = contentDescription
            role = Role.Button
        },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, null, modifier = Modifier.size(19.dp), tint = tint)
        }
    }
}

@Composable
private fun ThemeToggleButton(actions: MainActions, darkTheme: Boolean) {
    val cs = MaterialTheme.colorScheme
    val desc = stringResource(if (darkTheme) R.string.switch_to_light else R.string.switch_to_dark)
    Surface(
        onClick = { actions.onToggleTheme(darkTheme) },
        shape = MaterialTheme.shapes.medium,
        color = cs.primaryContainer,
        contentColor = cs.onPrimaryContainer,
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.18f)),
        modifier = Modifier.size(40.dp).testTag("theme_toggle").semantics {
            contentDescription = desc
            role = Role.Button
        },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = darkTheme,
                transitionSpec = {
                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.75f)) togetherWith
                        (fadeOut(tween(100)) + scaleOut(targetScale = 0.75f))
                },
                label = "themeIcon",
            ) { isDark ->
                AppIcon(
                    icon = if (isDark) AppIcons.sun(cs.onPrimaryContainer) else AppIcons.moon(cs.onPrimaryContainer),
                    color = cs.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun LanguageRow(actions: MainActions, state: MainUiState) {
    val cs = MaterialTheme.colorScheme
    val autoLabel = stringResource(R.string.auto_label)
    val chooseDesc = stringResource(R.string.choose_language_desc)
    val pillLabel = if (state.language == Language.AUTO) autoLabel else (state.languageInfo?.nativeName ?: state.language.code)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = actions.onLanguageClick,
            shape = MaterialTheme.shapes.large,
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outline),
            contentColor = cs.onSurface,
            modifier = Modifier.heightIn(min = 42.dp).testTag("language_pill").semantics {
                contentDescription = chooseDesc
                role = Role.Button
                stateDescription = pillLabel
            },
        ) {
            Row(Modifier.padding(start = 16.dp, end = 11.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pillLabel,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 190.dp),
                )
                Spacer(Modifier.width(5.dp))
                AppIcon(AppIcons.chevronDown(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(18.dp))
            }
        }
        if (state.language == Language.AUTO) {
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.detects_language),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrepareRow(p: PreparationUi.Preparing) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("preparing_row").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(modifier = Modifier.size(20.dp), color = cs.primary)
                Spacer(Modifier.width(10.dp))
                Text(p.text, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            val fraction = p.fraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = cs.primary,
                    trackColor = cs.outlineVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text("${(fraction.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.testTag("progress_percent"))
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = cs.primary,
                    trackColor = cs.outlineVariant,
                )
            }
        }
    }
}

@Composable
private fun DetectedChip(info: LanguageInfo) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.primaryContainer,
        contentColor = cs.onPrimaryContainer,
        shape = CircleShape,
        modifier = Modifier.padding(top = 10.dp).testTag("detected_chip").semantics(mergeDescendants = true) {},
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(cs.primary))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.detected_chip, info.nativeName), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EmptyState() {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(bottom = 16.dp, top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = cs.primaryContainer,
            modifier = Modifier.size(88.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WaveMark() }
        }
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.displayLarge, color = cs.onBackground)
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.empty_description),
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("empty_state"),
        )
        Spacer(Modifier.height(18.dp))
        Surface(
            shape = MaterialTheme.shapes.large,
            color = cs.surfaceContainerLow,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(AppIcons.file(cs.primary), cs.primary, Modifier.size(18.dp))
                Spacer(Modifier.width(9.dp))
                Text(
                    stringResource(R.string.empty_file_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.testTag("open_file_hint"),
                )
            }
        }
    }
}

@Composable
private fun WaveMark() {
    val cs = MaterialTheme.colorScheme
    val heights = listOf(10.dp, 20.dp, 30.dp, 17.dp, 9.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (h in heights) {
            Box(Modifier.width(3.5.dp).height(h).clip(CircleShape).background(cs.primary))
        }
    }
}

@Composable
private fun ListeningState() {
    val cs = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "listen")
    val alpha by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "alpha")
    val scale by transition.animateFloat(0.9f, 1.15f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "listenScale")
    Column(Modifier.fillMaxSize().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Box(Modifier.size(20.dp).graphicsLayer { this.alpha = alpha; scaleX = scale; scaleY = scale }.clip(CircleShape).background(cs.primary))
        }
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.listening), style = MaterialTheme.typography.titleLarge, color = cs.onBackground, modifier = Modifier.testTag("status_text"))
    }
}


@Composable
private fun TranscriptArea(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val committed = state.transcript.committed
    val partial = state.transcript.partial
    val full = Transcript.join(committed, partial)
    val direction = if (Transcript.isRtl(full)) LayoutDirection.Rtl else LayoutDirection.Ltr
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.transcript_label), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            val hasText = !state.transcript.isEmpty
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val copyIcon = AppIcons.copy(cs.onSurface)
                val copiedIcon = AppIcons.check(cs.onPrimaryContainer)
                TranscriptAction(
                    icon = if (state.copied) copiedIcon else copyIcon,
                    label = stringResource(if (state.copied) R.string.copied else R.string.copy),
                    tag = "copy_transcript",
                    enabled = hasText,
                    highlighted = state.copied,
                    onClick = actions.onCopyTranscript,
                )
                TranscriptAction(
                    icon = AppIcons.share(cs.onSurface),
                    label = stringResource(R.string.share),
                    tag = "share_transcript",
                    enabled = hasText,
                    onClick = actions.onShareTranscript,
                )
                if (!state.recording && !state.transcribingFile) {
                    TextButton(
                        onClick = actions.onClearTranscript,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 36.dp).testTag("clear_transcript"),
                    ) { Text(stringResource(R.string.clear), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val annotated: AnnotatedString = buildAnnotatedString {
            append(committed)
            if (committed.isNotEmpty() && partial.isNotEmpty()) {
                val sep = if (committed.last().isWhitespace() || partial.first().isWhitespace()) "" else " "
                append(sep)
                pushStyle(SpanStyle(color = cs.onBackground.copy(alpha = 0.5f)))
                append(partial)
                pop()
            } else if (partial.isNotEmpty()) {
                pushStyle(SpanStyle(color = cs.onBackground.copy(alpha = 0.65f)))
                append(partial)
                pop()
            }
        }
        CompositionLocalProvider(
            LocalLayoutDirection provides direction,
            LocalContentColor provides cs.onBackground,
        ) {
            SelectionContainer {
                Text(
                    annotated,
                    style = TextStyle(
                        fontFamily = Vazirmatn,
                        fontWeight = FontWeight.Medium,
                        fontSize = 26.sp,
                        lineHeight = 37.sp,
                        textAlign = TextAlign.Start,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("transcript").semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (state.recording) {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(cs.primary))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.listening), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.testTag("status_text"))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun TranscriptAction(
    icon: ImageVector,
    label: String,
    tag: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val content = if (!enabled) cs.onSurfaceVariant.copy(alpha = 0.45f) else if (highlighted) cs.onPrimaryContainer else cs.onSurface
    val bg = if (highlighted) cs.primaryContainer else cs.surfaceContainerHigh
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (enabled) bg else cs.surfaceContainerLow,
        contentColor = content,
        modifier = Modifier.heightIn(min = 34.dp).testTag(tag),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(icon, content, Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FileProgressRow(fraction: Float?) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("progress_row").semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LoadingIndicator(modifier = Modifier.size(18.dp), color = cs.primary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.transcribing), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            Spacer(Modifier.weight(1f))
            Text(fraction?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "…", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = cs.primary,
                trackColor = cs.outlineVariant,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = cs.primary,
                trackColor = cs.outlineVariant,
            )
        }
    }
}

@Composable
private fun ErrorBanner(error: UiError, state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val dismissDesc = stringResource(R.string.dismiss_error_desc)
    Surface(
        color = cs.errorContainer,
        contentColor = cs.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("error_banner").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
    ) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(error.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (state.preparation is PreparationUi.Failed && !state.recording) {
                TextButton(onClick = actions.onRetryPrepare, modifier = Modifier.testTag("error_retry")) {
                    Text(stringResource(R.string.retry), style = MaterialTheme.typography.labelLarge, color = cs.onErrorContainer)
                }
            }
            IconButton(onClick = actions.onDismissError, modifier = Modifier.size(36.dp).testTag("error_dismiss").semantics { contentDescription = dismissDesc }) {
                AppIcon(AppIcons.close(cs.onErrorContainer), cs.onErrorContainer, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ActionDock(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val openDesc = stringResource(R.string.open_audio_desc)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outline),
        contentColor = cs.onSurface,
        modifier = Modifier.fillMaxWidth().testTag("action_dock"),
    ) {
        Row(Modifier.padding(7.dp).height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            val fileEnabled = !state.recording && !state.transcribingFile
            val fileTint = if (fileEnabled) cs.onSurface else cs.onSurface.copy(alpha = 0.35f)
            Surface(
                onClick = actions.onOpenFile,
                enabled = fileEnabled,
                shape = CircleShape,
                color = if (fileEnabled) cs.surfaceContainerHigh else Color.Transparent,
                contentColor = fileTint,
                modifier = Modifier.heightIn(min = 44.dp).testTag("open_file_button").semantics {
                    contentDescription = openDesc
                    role = Role.Button
                },
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(AppIcons.file(fileTint), fileTint, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.open_audio), style = MaterialTheme.typography.labelLarge, color = fileTint)
                }
            }
            Spacer(Modifier.weight(1f))
            RecordButton(state, actions)
        }
    }
}

@Composable
private fun RecordButton(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val recording = state.recording
    val enabled = !state.transcribingFile && state.preparation !is PreparationUi.Preparing
    val content = if (enabled || recording) cs.onPrimary else cs.onPrimary.copy(alpha = 0.5f)
    val startDesc = stringResource(R.string.start_recording_desc)
    val stopDesc = stringResource(R.string.stop_recording_desc)
    val recState = stringResource(R.string.recording_state)
    val idleState = stringResource(R.string.idle_state)
    Box(contentAlignment = Alignment.Center) {
        if (recording) {
            val transition = rememberInfiniteTransition(label = "ring")
            val scale by transition.animateFloat(1f, 1.45f, infiniteRepeatable(tween(1150, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "scale")
            val alpha by transition.animateFloat(0.28f, 0f, infiniteRepeatable(tween(1150, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "ringAlpha")
            Box(
                Modifier
                    .size(46.dp)
                    .graphicsLayer { this.alpha = alpha; scaleX = scale; scaleY = scale }
                    .clip(CircleShape)
                    .background(cs.primary)
            )
        }
        Surface(
            onClick = actions.onRecordClick,
            enabled = enabled || recording,
            shape = CircleShape,
            color = cs.primary,
            contentColor = cs.onPrimary,
            modifier = Modifier
                .height(44.dp)
                .widthIn(min = 114.dp)
                .testTag("record_button")
                .semantics {
                    contentDescription = if (recording) stopDesc else startDesc
                    role = Role.Button
                    stateDescription = if (recording) recState else idleState
                },
        ) {
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                AppIcon(if (recording) AppIcons.stop(content) else AppIcons.mic(content), content, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (recording) R.string.stop else R.string.record), style = MaterialTheme.typography.labelLarge, color = content)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageSheet(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val catalog = remember { Language.catalog() }
    val preferred = remember(catalog) {
        listOfNotNull(catalog.firstOrNull { it.code == "en" }, catalog.firstOrNull { it.code == "fa" })
    }
    val filtered = remember(query, catalog) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) catalog
        else catalog.filter {
            it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                it.code.lowercase().contains(q) || it.bcp47.lowercase().contains(q) || it.baseCode.lowercase().contains(q)
        }
    }
    val preferredCodes = remember(preferred) { preferred.map { it.code }.toSet() }
    ModalBottomSheet(
        onDismissRequest = actions.onDismissLanguageSheet,
        sheetState = sheetState,
        containerColor = cs.surfaceContainer,
        contentColor = cs.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = cs.outlineVariant) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f).padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            Spacer(Modifier.height(12.dp))
            SearchField(query, { query = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("language_list")) {
                item(key = "auto") {
                    ChoiceRow(
                        title = stringResource(R.string.automatic),
                        subtitle = stringResource(R.string.automatic_subtitle),
                        selected = state.language == Language.AUTO,
                        onClick = { actions.onSelectLanguage(Language.AUTO) },
                        tag = "language_row_auto",
                    )
                }
                if (query.isBlank()) {
                    item(key = "preferred_header") {
                        SectionLabel(stringResource(R.string.preferred_languages), Modifier.padding(top = 14.dp, bottom = 4.dp))
                    }
                    items(preferred, key = { "preferred_${it.code}" }) { info ->
                        LanguageChoice(info, state, actions, rtlTitle = Transcript.isRtl(info.nativeName))
                    }
                    item(key = "all_header") {
                        SectionLabel(stringResource(R.string.all_languages), Modifier.padding(top = 16.dp, bottom = 4.dp))
                    }
                    items(filtered.filter { it.code !in preferredCodes }, key = { it.code }) { info ->
                        LanguageChoice(info, state, actions, rtlTitle = Transcript.isRtl(info.nativeName))
                    }
                } else {
                    if (filtered.isEmpty()) {
                        item(key = "no_results") {
                            Text(
                                stringResource(R.string.search_languages),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp),
                            )
                        }
                    }
                    items(filtered, key = { it.code }) { info ->
                        LanguageChoice(info, state, actions, rtlTitle = Transcript.isRtl(info.nativeName))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun LanguageChoice(info: LanguageInfo, state: MainUiState, actions: MainActions, rtlTitle: Boolean) {
    val size = state.packSizes[info.packId]
    val installed = state.installedPacks.contains(info.packId)
    val installedLabel = stringResource(R.string.installed)
    val subtitle = buildString {
        append(info.displayName)
        append(" · ")
        append(info.bcp47)
        if (size != null) { append(" · "); append(Transcript.formatBytes(size)) }
        if (installed) { append(" · "); append(installedLabel) }
    }
    ChoiceRow(
        title = info.nativeName,
        subtitle = subtitle,
        selected = state.language.code.equals(info.code, ignoreCase = true) && state.language != Language.AUTO,
        onClick = { actions.onSelectLanguage(Language.of(info.code)) },
        tag = "language_row_${info.code}",
        rtlTitle = rtlTitle,
    )
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val searchDesc = stringResource(R.string.search_languages)
    Row(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(cs.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(AppIcons.search(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.weight(1f).testTag("language_search").semantics { contentDescription = searchDesc },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(stringResource(R.string.search_languages), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            val clearDesc = stringResource(R.string.clear_search_desc)
            Box(Modifier.size(24.dp).clip(CircleShape).clickable { onValueChange("") }.semantics { contentDescription = clearDesc }, contentAlignment = Alignment.Center) {
                AppIcon(AppIcons.close(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, tag: String, rtlTitle: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val selectedDesc = stringResource(R.string.selected_desc)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) cs.primaryContainer else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.Button)
            .padding(vertical = 11.dp, horizontal = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (rtlTitle) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) cs.onPrimaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) cs.onPrimaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        if (selected) {
            AppIcon(AppIcons.check(cs.primary), cs.primary, Modifier.size(20.dp), contentDescription = selectedDesc)
        } else {
            Spacer(Modifier.size(20.dp))
        }
    }
}

private data class SettingInfo(@androidx.annotation.StringRes val titleRes: Int, @androidx.annotation.StringRes val bodyRes: Int)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSheet(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var infoDialog by remember { mutableStateOf<SettingInfo?>(null) }
    val settings = state.settings
    ModalBottomSheet(
        onDismissRequest = actions.onDismissSettings,
        sheetState = sheetState,
        containerColor = cs.surfaceContainer,
        contentColor = cs.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = cs.outlineVariant) },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp),
        ) {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))

            // Appearance
            SectionLabel(stringResource(R.string.section_appearance), Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(6.dp))
            SettingCard(
                title = stringResource(R.string.theme_title),
                summary = stringResource(R.string.theme_summary),
                infoTag = "info_theme",
                onInfo = { infoDialog = SettingInfo(R.string.theme_title, R.string.theme_info) },
            ) {
                val modes = listOf(ThemeMode.System to R.string.theme_system, ThemeMode.Light to R.string.theme_light, ThemeMode.Dark to R.string.theme_dark)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = state.themeMode == mode,
                            onClick = { actions.onSetThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            modifier = Modifier.testTag("theme_${mode.name.lowercase()}"),
                        ) { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            SectionLabel(stringResource(R.string.section_recognition))
            Spacer(Modifier.height(6.dp))

            SettingSwitchCard(
                title = stringResource(R.string.paragraphing_title),
                summary = stringResource(R.string.paragraphing_summary),
                checked = settings.paragraphing,
                onChange = actions.onToggleParagraphing,
                switchTag = "switch_paragraphing",
                infoTag = "info_paragraphing",
                onInfo = { infoDialog = SettingInfo(R.string.paragraphing_title, R.string.paragraphing_info) },
            )
            SettingSwitchCard(
                title = stringResource(R.string.lowcpu_title),
                summary = stringResource(R.string.lowcpu_summary),
                checked = settings.lowCpu,
                onChange = actions.onToggleLowCpu,
                switchTag = "switch_lowcpu",
                infoTag = "info_lowcpu",
                onInfo = { infoDialog = SettingInfo(R.string.lowcpu_title, R.string.lowcpu_info) },
            )
            SettingCard(
                title = stringResource(R.string.recognition_mode_title),
                summary = stringResource(R.string.recognition_mode_summary),
                infoTag = "info_recognition_mode",
                onInfo = { infoDialog = SettingInfo(R.string.recognition_mode_title, R.string.recognition_mode_info) },
            ) {
                val modes = listOf(
                    RecognitionMode.Fast to R.string.mode_fast,
                    RecognitionMode.Balanced to R.string.mode_balanced,
                    RecognitionMode.Accurate to R.string.mode_accurate,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = settings.recognitionMode == mode,
                            onClick = { actions.onSetRecognitionMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            modifier = Modifier.testTag("mode_${mode.name.lowercase()}"),
                        ) { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            SettingStepperCard(
                title = stringResource(R.string.beam_title),
                summary = stringResource(R.string.beam_summary),
                valueText = if (settings.beamWidth == 0) stringResource(R.string.beam_default) else settings.beamWidth.toString(),
                canMinus = settings.beamWidth > 0,
                canPlus = settings.beamWidth < 8,
                onMinus = { actions.onSetBeam((settings.beamWidth - 1).coerceAtLeast(0)) },
                onPlus = { actions.onSetBeam((settings.beamWidth + 1).coerceAtMost(8)) },
                tag = "beam",
                infoTag = "info_beam",
                onInfo = { infoDialog = SettingInfo(R.string.beam_title, R.string.beam_info) },
            )
            SettingStepperCard(
                title = stringResource(R.string.threads_title),
                summary = stringResource(R.string.threads_summary),
                valueText = if (settings.threads == 0) stringResource(R.string.threads_auto) else settings.threads.toString(),
                canMinus = settings.threads > 0,
                canPlus = settings.threads < 8,
                onMinus = { actions.onSetThreads((settings.threads - 1).coerceAtLeast(0)) },
                onPlus = { actions.onSetThreads((settings.threads + 1).coerceAtMost(8)) },
                tag = "threads",
                infoTag = "info_threads",
                onInfo = { infoDialog = SettingInfo(R.string.threads_title, R.string.threads_info) },
            )

            Spacer(Modifier.height(14.dp))
            SectionLabel(stringResource(R.string.section_app_language))
            Spacer(Modifier.height(6.dp))
            SettingCard(
                title = stringResource(R.string.language_title),
                summary = stringResource(R.string.app_language_summary),
                infoTag = "info_app_language",
                onInfo = { infoDialog = SettingInfo(R.string.language_title, R.string.app_language_info) },
            ) {
                val langs = listOf(AppLanguage.English to R.string.language_english, AppLanguage.Persian to R.string.language_persian)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    langs.forEachIndexed { index, (lang, label) ->
                        SegmentedButton(
                            selected = state.appLanguage == lang,
                            onClick = { actions.onSetAppLanguage(lang) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = langs.size),
                            modifier = Modifier.testTag("app_language_${lang.code}"),
                        ) { Text(stringResource(label), maxLines = 1) }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionLabel(stringResource(R.string.section_keyboard))
            Spacer(Modifier.height(6.dp))
            SettingCard(
                title = stringResource(R.string.keyboard_title),
                summary = stringResource(R.string.keyboard_summary),
                infoTag = "info_keyboard",
                onInfo = { infoDialog = SettingInfo(R.string.keyboard_title, R.string.keyboard_info) },
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = actions.onEnableKeyboard,
                        shape = MaterialTheme.shapes.small,
                        color = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer,
                        modifier = Modifier.testTag("enable_keyboard"),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(AppIcons.keyboard(cs.onPrimaryContainer), cs.onPrimaryContainer, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.enable_keyboard), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    Surface(
                        onClick = actions.onPickKeyboard,
                        shape = MaterialTheme.shapes.small,
                        color = cs.surfaceContainerHigh,
                        contentColor = cs.onSurface,
                        modifier = Modifier.testTag("pick_keyboard"),
                    ) {
                        Text(
                            stringResource(R.string.pick_keyboard),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = cs.outlineVariant)
            Spacer(Modifier.height(14.dp))
            SectionLabel(stringResource(R.string.section_model_storage))
            Spacer(Modifier.height(6.dp))
            Text(
                pluralStringResource(R.plurals.packs_count, state.cache.installedPacks, state.cache.installedPacks, Transcript.formatBytes(state.cache.bytes)),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                modifier = Modifier.testTag("cache_info"),
            )
            TextButton(
                onClick = actions.onClearModels,
                enabled = state.cache.installedPacks > 0,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                modifier = Modifier.testTag("clear_models"),
            ) {
                Text(
                    stringResource(R.string.clear_models),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.cache.installedPacks > 0) cs.error else cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().testTag("about_block")) {
                Text(
                    stringResource(R.string.about_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.testTag("about_text"),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.about_author),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                    modifier = Modifier.testTag("about_author"),
                )
                TextButton(
                    onClick = actions.onOpenGithub,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("about_github"),
                ) {
                    Text(stringResource(R.string.about_github), style = MaterialTheme.typography.labelMedium, color = cs.primary)
                }
            }
        }
    }
    infoDialog?.let { dialog ->
        val dialogTitle = stringResource(R.string.setting_info_title) + " · " + stringResource(dialog.titleRes)
        val dialogBody = stringResource(dialog.bodyRes)
        AlertDialog(
            onDismissRequest = { infoDialog = null },
            title = { Text(dialogTitle, style = MaterialTheme.typography.titleMedium) },
            text = { Text(dialogBody, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("setting_info_text")) },
            confirmButton = {
                TextButton(onClick = { infoDialog = null }, modifier = Modifier.testTag("setting_info_confirm")) {
                    Text(stringResource(R.string.got_it))
                }
            },
            modifier = Modifier.testTag("setting_info_dialog"),
        )
    }
}

@Composable
private fun SettingCard(
    title: String,
    summary: String,
    infoTag: String,
    onInfo: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val infoDesc = stringResource(R.string.setting_info_title)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                IconButton(
                    onClick = onInfo,
                    modifier = Modifier.size(36.dp).testTag(infoTag).semantics { contentDescription = "$infoDesc: $title" },
                ) { AppIcon(AppIcons.info(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(19.dp)) }
            }
            Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(end = 6.dp))
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(end = 6.dp)) { content() }
        }
    }
}

@Composable
private fun SettingSwitchCard(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    switchTag: String,
    infoTag: String,
    onInfo: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val infoDesc = stringResource(R.string.setting_info_title)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                IconButton(
                    onClick = onInfo,
                    modifier = Modifier.size(36.dp).testTag(infoTag).semantics { contentDescription = "$infoDesc: $title" },
                ) { AppIcon(AppIcons.info(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(19.dp)) }
                Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(switchTag))
            }
            Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

@Composable
private fun SettingStepperCard(
    title: String,
    summary: String,
    valueText: String,
    canMinus: Boolean,
    canPlus: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    tag: String,
    infoTag: String,
    onInfo: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val infoDesc = stringResource(R.string.setting_info_title)
    val decDesc = stringResource(R.string.decrease_desc, title)
    val incDesc = stringResource(R.string.increase_desc, title)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                IconButton(
                    onClick = onInfo,
                    modifier = Modifier.size(36.dp).testTag(infoTag).semantics { contentDescription = "$infoDesc: $title" },
                ) { AppIcon(AppIcons.info(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(19.dp)) }
                IconButton(
                    onClick = onMinus,
                    enabled = canMinus,
                    modifier = Modifier.testTag("${tag}_minus").semantics { contentDescription = decDesc },
                ) {
                    AppIcon(AppIcons.minus(if (canMinus) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f)), if (canMinus) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f), Modifier.size(16.dp))
                }
                Text(
                    valueText,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 62.dp).testTag("${tag}_value"),
                )
                IconButton(
                    onClick = onPlus,
                    enabled = canPlus,
                    modifier = Modifier.testTag("${tag}_plus").semantics { contentDescription = incDesc },
                ) {
                    AppIcon(AppIcons.plus(if (canPlus) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f)), if (canPlus) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f), Modifier.size(16.dp))
                }
            }
            Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
        }
    }
}
