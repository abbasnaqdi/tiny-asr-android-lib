package com.tinyasr.sample.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState
import com.tinyasr.sample.presentation.ModelUpdateUi
import com.tinyasr.sample.presentation.PreparationUi
import com.tinyasr.sample.presentation.TranscriptUi
import kotlinx.coroutines.delay
import com.tinyasr.sample.presentation.UiError
import com.tinyasr.sample.presentation.CacheInfo

@Composable
fun MainScreen(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val darkTheme = LocalDarkTheme.current
    Box(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("main_screen")
            .semantics { }
    ) {
        CompositionLocalProvider(LocalContentColor provides cs.onBackground) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp),
            ) {
                TopBar(actions, darkTheme)
                LanguageRow(actions, state)
                AnimatedVisibility(state.preparation is PreparationUi.Preparing) {
                    (state.preparation as? PreparationUi.Preparing)?.let { PrepareRow(it) }
                }
                AnimatedVisibility(state.language == Language.AUTO && state.detectedLanguage != null) {
                    state.detectedLanguage?.let { DetectedChip(it) }
                }
                ModelUpdateBanner(state, actions)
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
        }
        if (state.languageSheetOpen) LanguageSheet(state, actions)
        if (state.settingsSheetOpen) SettingsSheet(state, actions)
        if (state.translateLanguageSheetOpen) TranslateLanguageSheet(state, actions)
    }
}

@Composable
private fun TopBar(actions: MainActions, darkTheme: Boolean) {
    val cs = MaterialTheme.colorScheme
    val themeDesc = stringResource(if (darkTheme) R.string.switch_to_light else R.string.switch_to_dark)
    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = cs.onBackground,
        )
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(8.dp).clip(CircleShape).background(cs.primary))
        Spacer(Modifier.weight(1f))
        GhostIconButton(
            icon = if (darkTheme) AppIcons.sun(cs.onBackground) else AppIcons.moon(cs.onBackground),
            tint = cs.onBackground,
            contentDescription = themeDesc,
            onClick = { actions.onToggleTheme(darkTheme) },
            tag = "theme_toggle",
        )
        Spacer(Modifier.width(2.dp))
        GhostIconButton(
            icon = AppIcons.sliders(cs.onBackground),
            tint = cs.onBackground,
            contentDescription = stringResource(R.string.open_settings_desc),
            onClick = actions.onSettingsClick,
            tag = "settings_button",
        )
    }
}

@Composable
private fun LanguageRow(actions: MainActions, state: MainUiState) {
    val cs = MaterialTheme.colorScheme
    val updating = state.modelUpdate is ModelUpdateUi.Updating
    val autoLabel = stringResource(R.string.auto_label)
    val chooseDesc = stringResource(R.string.choose_language_desc)
    val pillLabel = if (state.language == Language.AUTO) autoLabel else (state.languageInfo?.nativeName ?: state.language.code)
    Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(cs.surfaceVariant)
                .clickable(enabled = !updating, role = Role.Button, onClick = actions.onLanguageClick)
                .testTag("language_pill")
                .semantics {
                    contentDescription = chooseDesc
                    role = Role.Button
                    stateDescription = pillLabel
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pillLabel,
                style = MaterialTheme.typography.titleMedium,
                color = cs.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp),
            )
            Spacer(Modifier.width(4.dp))
            AppIcon(AppIcons.chevronDown(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(20.dp))
        }
        if (state.language == Language.AUTO) {
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.detects_language),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ModelUpdateBanner(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val update = state.modelUpdate
    if (update is ModelUpdateUi.Idle || update is ModelUpdateUi.UpToDate) return
    val text = modelUpdateStatusText(update) ?: return
    val busy = update is ModelUpdateUi.Checking || update is ModelUpdateUi.Updating
    LaunchedEffect(update) {
        if (update is ModelUpdateUi.Updated) {
            delay(6_000)
            actions.onDismissModelUpdateBanner()
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("model_update_banner")
            .semantics(mergeDescendants = true) {},
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = if (update is ModelUpdateUi.Failed) cs.error else cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            val actionLabel = when (update) {
                is ModelUpdateUi.Failed -> stringResource(R.string.model_updates_action_retry)
                is ModelUpdateUi.Available -> stringResource(R.string.model_updates_action_update)
                else -> null
            }
            if (!busy && actionLabel != null) {
                GhostTextButton(
                    text = actionLabel,
                    onClick = actions.onCheckModelUpdates,
                    color = cs.primary,
                    modifier = Modifier.testTag("model_update_banner_action"),
                )
            }
            if (!busy && (update is ModelUpdateUi.Updated || update is ModelUpdateUi.Failed)) {
                GhostIconButton(
                    icon = AppIcons.close(cs.onSurfaceVariant),
                    tint = cs.onSurfaceVariant,
                    contentDescription = stringResource(R.string.cancel),
                    onClick = actions.onDismissModelUpdateBanner,
                    tag = "model_update_banner_dismiss",
                )
            }
        }
        if (update is ModelUpdateUi.Updating) {
            Spacer(Modifier.height(6.dp))
            val fraction = update.progress?.overallFraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = cs.primary,
                    trackColor = cs.surfaceContainerHighest,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = cs.primary,
                    trackColor = cs.surfaceContainerHighest,
                )
            }
        }
    }
}

@Composable
private fun PrepareRow(p: PreparationUi.Preparing) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("preparing_row").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.text, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
            val fraction = p.fraction
            if (fraction != null) {
                Text("${(fraction.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.testTag("progress_percent"))
            }
        }
        Spacer(Modifier.height(7.dp))
        if (p.fraction != null) {
            LinearProgressIndicator(
                progress = { p.fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = cs.primary,
                trackColor = cs.surfaceVariant,
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = cs.primary, trackColor = cs.surfaceVariant)
        }
    }
}

@Composable
private fun DetectedChip(info: LanguageInfo) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.padding(top = 6.dp).testTag("detected_chip").semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(cs.primary))
        Spacer(Modifier.width(7.dp))
        Text(stringResource(R.string.detected_chip, info.nativeName), style = MaterialTheme.typography.labelMedium, color = cs.primary)
    }
}

@Composable
private fun EmptyState() {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WaveMark()
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.displayLarge, color = cs.onBackground)
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.empty_description),
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("empty_state"),
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
            AppIcon(AppIcons.file(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.empty_file_hint),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("open_file_hint"),
            )
        }
    }
}

@Composable
private fun WaveMark() {
    val cs = MaterialTheme.colorScheme
    val heights = listOf(12.dp, 24.dp, 34.dp, 20.dp, 10.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (h in heights) {
            Box(Modifier.width(4.dp).height(h).clip(CircleShape).background(cs.primary))
        }
    }
}

@Composable
private fun ListeningState() {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(cs.primary))
        Spacer(Modifier.height(14.dp))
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
    LaunchedEffect(full) {
        if (full.isNotEmpty()) scroll.animateScrollTo(scroll.maxValue)
    }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.transcript_label), style = MaterialTheme.typography.labelMedium, color = cs.primary)
            Spacer(Modifier.weight(1f))
            val hasText = !state.transcript.isEmpty
            GhostIconButton(
                icon = if (state.copied) AppIcons.check(cs.primary) else AppIcons.copy(if (hasText) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.4f)),
                tint = if (hasText) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.4f),
                contentDescription = stringResource(if (state.copied) R.string.copied else R.string.copy),
                onClick = actions.onCopyTranscript,
                tag = "copy_transcript",
                enabled = hasText,
            )
            GhostIconButton(
                icon = AppIcons.share(if (hasText) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f)),
                tint = if (hasText) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f),
                contentDescription = stringResource(R.string.share),
                onClick = actions.onShareTranscript,
                tag = "share_transcript",
                enabled = hasText,
            )
            if (!state.recording && !state.transcribingFile) {
                GhostIconButton(
                    icon = AppIcons.close(cs.onSurfaceVariant),
                    tint = cs.onSurfaceVariant,
                    contentDescription = stringResource(R.string.clear),
                    onClick = actions.onClearTranscript,
                    tag = "clear_transcript",
                )
            }
        }
        Hairline()
        Spacer(Modifier.height(14.dp))
        val annotated = buildAnnotatedString {
            append(committed)
            if (committed.isNotEmpty() && partial.isNotEmpty()) {
                val sep = if (committed.last().isWhitespace() || partial.first().isWhitespace()) "" else " "
                append(sep)
                pushStyle(SpanStyle(color = cs.onBackground.copy(alpha = 0.45f)))
                append(partial)
                pop()
            } else if (partial.isNotEmpty()) {
                pushStyle(SpanStyle(color = cs.onBackground.copy(alpha = 0.6f)))
                append(partial)
                pop()
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides direction, LocalContentColor provides cs.onBackground) {
            SelectionContainer {
                Text(
                    annotated,
                    style = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 24.sp, lineHeight = 34.sp, textAlign = TextAlign.Start),
                    modifier = Modifier.fillMaxWidth().testTag("transcript").semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (state.recording) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(cs.primary))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.listening), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.testTag("status_text"))
            }
        }
        if (state.translationEnabled || state.translating || state.translatedText.isNotBlank()) {
            Spacer(Modifier.height(18.dp))
            TranslationCard(state, actions)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun TranslationCard(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val shownTarget = if (state.translationTarget == Language.AUTO) state.resolvedTranslationTarget else state.translationTarget
    val targetInfo = shownTarget?.let { t -> state.translationLanguages.firstOrNull { it.code == t.code } }
    val targetLabel = if (shownTarget == null) stringResource(R.string.translation_auto_label)
        else targetInfo?.nativeName ?: shownTarget.code.uppercase()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(cs.surfaceVariant)
            .padding(16.dp)
            .testTag("translation_card"),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(AppIcons.translate(cs.primary), cs.primary, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.translation_result_label, targetLabel),
                style = MaterialTheme.typography.labelMedium,
                color = cs.primary,
                modifier = Modifier.weight(1f),
            )
            if (state.translatedText.isNotBlank()) {
                GhostIconButton(
                    icon = if (state.copiedTranslation) AppIcons.check(cs.primary) else AppIcons.copy(cs.primary),
                    tint = cs.primary,
                    contentDescription = stringResource(if (state.copiedTranslation) R.string.copied else R.string.copy_translation),
                    onClick = actions.onCopyTranslation,
                    tag = "copy_translation",
                )
            }
        }
        if (state.translating) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.translating), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.testTag("translating_text"))
            Spacer(Modifier.height(8.dp))
            val fraction = state.translationProgress
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = cs.primary,
                    trackColor = cs.surfaceContainerHighest,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = cs.primary, trackColor = cs.surfaceContainerHighest)
            }
        } else if (state.translatedText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            val rtl = Transcript.isRtl(state.translatedText)
            val dir = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides dir, LocalContentColor provides cs.onSurface) {
                SelectionContainer {
                    Text(
                        state.translatedText,
                        style = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 30.sp),
                        modifier = Modifier.fillMaxWidth().testTag("translation_text"),
                    )
                }
            }
        }
    }
}

@Composable
private fun FileProgressRow(fraction: Float?) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("progress_row").semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.transcribing), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(fraction?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "…", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = cs.primary,
                trackColor = cs.surfaceVariant,
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = cs.primary, trackColor = cs.surfaceVariant)
        }
    }
}

@Composable
private fun ErrorBanner(error: UiError, state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(cs.errorContainer)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            .testTag("error_banner")
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(error.message, style = MaterialTheme.typography.bodySmall, color = cs.onErrorContainer, modifier = Modifier.weight(1f))
        if (state.preparation is PreparationUi.Failed && !state.recording) {
            GhostTextButton(text = stringResource(R.string.retry), onClick = actions.onRetryPrepare, color = cs.onErrorContainer, modifier = Modifier.testTag("error_retry"))
        }
        GhostIconButton(
            icon = AppIcons.close(cs.onErrorContainer),
            tint = cs.onErrorContainer,
            contentDescription = stringResource(R.string.dismiss_error_desc),
            onClick = actions.onDismissError,
            tag = "error_dismiss",
        )
    }
}

@Composable
private fun ActionDock(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    val updating = state.modelUpdate is ModelUpdateUi.Updating
    val fileEnabled = !state.recording && !state.transcribingFile && !updating
    Column(Modifier.fillMaxWidth().testTag("action_dock")) {
        Hairline()
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(58.dp), verticalAlignment = Alignment.CenterVertically) {
            val fileTint = if (fileEnabled) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f)
            val openDesc = stringResource(R.string.open_audio_desc)
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(enabled = fileEnabled, role = Role.Button, onClick = actions.onOpenFile)
                    .testTag("open_file_button")
                    .semantics {
                        contentDescription = openDesc
                        role = Role.Button
                    }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(AppIcons.file(fileTint), fileTint, Modifier.size(24.dp))
                Spacer(Modifier.width(9.dp))
                Text(stringResource(R.string.open_audio), style = MaterialTheme.typography.labelLarge, color = fileTint)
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
    val enabled = !state.transcribingFile && state.preparation !is PreparationUi.Preparing && state.modelUpdate !is ModelUpdateUi.Updating
    val fg = if (enabled || recording) cs.onPrimary else cs.onPrimary.copy(alpha = 0.5f)
    val startDesc = stringResource(R.string.start_recording_desc)
    val stopDesc = stringResource(R.string.stop_recording_desc)
    val recState = stringResource(R.string.recording_state)
    val idleState = stringResource(R.string.idle_state)
    Row(
        Modifier
            .height(52.dp)
            .widthIn(min = 132.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(if (enabled || recording) cs.primary else cs.primary.copy(alpha = 0.38f))
            .clickable(enabled = enabled || recording, role = Role.Button, onClick = actions.onRecordClick)
            .testTag("record_button")
            .semantics {
                contentDescription = if (recording) stopDesc else startDesc
                role = Role.Button
                stateDescription = if (recording) recState else idleState
            }
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        AppIcon(if (recording) AppIcons.stop(fg) else AppIcons.mic(fg), fg, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (recording) R.string.stop else R.string.record), style = MaterialTheme.typography.labelLarge, color = fg)
    }
}
