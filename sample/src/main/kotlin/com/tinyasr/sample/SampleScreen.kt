package com.tinyasr.sample

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalLayoutDirection

@Composable
fun SampleScreen(state: SampleUiState, actions: SampleActions) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp)
        ) {
            TopBar(actions)
            Spacer(Modifier.height(4.dp))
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

@Composable
private fun TopBar(actions: SampleActions) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "TinyASR",
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.4.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.width(7.dp))
        Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.weight(1f))
        IconButton(
            onClick = actions.onSettingsClick,
            modifier = Modifier.size(44.dp).testTag("settings_button").semantics { contentDescription = "Settings" },
        ) {
            Icon(AppIcons.sliders(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f)), null, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun LanguageRow(actions: SampleActions, state: SampleUiState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = actions.onLanguageClick,
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.heightIn(min = 44.dp).testTag("language_pill").semantics {
                contentDescription = "Choose language"
                role = Role.Button
                stateDescription = state.languagePillLabel
            },
        ) {
            Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.languagePillLabel,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 190.dp),
                )
                Spacer(Modifier.width(4.dp))
                Icon(AppIcons.chevronDown(MaterialTheme.colorScheme.secondary), null, modifier = Modifier.size(18.dp))
            }
        }
        if (state.language == Language.AUTO) {
            Spacer(Modifier.width(12.dp))
            Text("Detects the spoken language", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PrepareRow(p: PreparationUi.Preparing) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("preparing_row").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(p.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            val fraction = p.fraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.height(6.dp))
                Text("${(fraction.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("progress_percent"))
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun DetectedChip(info: LanguageInfo) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(50),
        modifier = Modifier.padding(top = 10.dp).testTag("detected_chip").semantics(mergeDescendants = true) {},
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(7.dp))
            Text("Detected · ${info.nativeName}", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxSize().padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WaveMark()
        Spacer(Modifier.height(22.dp))
        Text("Speak.", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(12.dp))
        Text(
            "Record a thought or open an audio file.\nEverything stays on this device.",
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("empty_state"),
        )
    }
}

@Composable
private fun WaveMark() {
    val heights = listOf(10.dp, 20.dp, 30.dp, 16.dp, 8.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (h in heights) {
            Box(Modifier.width(4.dp).height(h).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)))
        }
    }
}

@Composable
private fun ListeningState() {
    val transition = rememberInfiniteTransition(label = "listen")
    val alpha by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "alpha")
    Column(Modifier.fillMaxSize().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(10.dp).graphicsLayer { this.alpha = alpha }.clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.height(14.dp))
        Text("Listening…", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.testTag("status_text"))
    }
}

@Composable
private fun TranscriptArea(state: SampleUiState, actions: SampleActions) {
    val scroll = rememberScrollState()
    val committed = state.transcript.committed
    val partial = state.transcript.partial
    val full = joinTranscript(committed, partial)
    val direction = if (isRtlText(full)) LayoutDirection.Rtl else LayoutDirection.Ltr
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("TRANSCRIPT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (!state.recording && !state.transcribingFile) {
                TextButton(
                    onClick = actions.onClearTranscript,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 36.dp).testTag("clear_transcript"),
                ) { Text("Clear", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.height(10.dp))
        val annotated: AnnotatedString = buildAnnotatedString {
            append(committed)
            if (committed.isNotEmpty() && partial.isNotEmpty()) {
                val sep = if (committed.last().isWhitespace() || partial.first().isWhitespace()) "" else " "
                append(sep)
                pushStyle(SpanStyle(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)))
                append(partial)
                pop()
            } else if (partial.isNotEmpty()) {
                pushStyle(SpanStyle(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)))
                append(partial)
                pop()
            }
        }
        CompositionLocalProvider(
            LocalLayoutDirection provides direction,
            LocalContentColor provides MaterialTheme.colorScheme.onBackground,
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
                Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Spacer(Modifier.width(8.dp))
                Text("Listening…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("status_text"))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun FileProgressRow(fraction: Float?) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("progress_row").semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Transcribing…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Text(fraction?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun ErrorBanner(error: UiError, state: SampleUiState, actions: SampleActions) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("error_banner").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
    ) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(error.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (state.preparation is PreparationUi.Failed && !state.recording) {
                TextButton(onClick = actions.onRetryPrepare, modifier = Modifier.testTag("error_retry")) {
                    Text("Retry", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            IconButton(onClick = actions.onDismissError, modifier = Modifier.size(36.dp).testTag("error_dismiss").semantics { contentDescription = "Dismiss error" }) {
                Icon(AppIcons.close(MaterialTheme.colorScheme.onErrorContainer), null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ActionDock(state: SampleUiState, actions: SampleActions) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().testTag("action_dock"),
    ) {
        Row(Modifier.padding(8.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            val fileEnabled = !state.recording && !state.transcribingFile
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = fileEnabled, role = Role.Button, onClick = actions.onOpenFile, interactionSource = remember { MutableInteractionSource() }, indication = null)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("open_file_button")
                    .semantics { contentDescription = "Open audio file"; role = Role.Button },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = if (fileEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                Icon(AppIcons.file(tint), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open file", style = MaterialTheme.typography.labelLarge, color = tint)
            }
            Spacer(Modifier.weight(1f))
            RecordButton(state, actions)
        }
    }
}

@Composable
private fun RecordButton(state: SampleUiState, actions: SampleActions) {
    val recording = state.recording
    val enabled = !state.transcribingFile && state.preparation !is PreparationUi.Preparing
    Box(contentAlignment = Alignment.Center) {
        if (recording) {
            val transition = rememberInfiniteTransition(label = "ring")
            val scale by transition.animateFloat(1f, 1.4f, infiniteRepeatable(tween(1150, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "scale")
            val alpha by transition.animateFloat(0.28f, 0f, infiniteRepeatable(tween(1150, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "ringAlpha")
            Box(
                Modifier
                    .size(46.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Surface(
            onClick = actions.onRecordClick,
            enabled = enabled || recording,
            shape = RoundedCornerShape(50),
            color = if (recording) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .height(46.dp)
                .widthIn(min = 118.dp)
                .testTag("record_button")
                .semantics {
                    contentDescription = if (recording) "Stop recording" else "Start recording"
                    role = Role.Button
                    stateDescription = if (recording) "Recording" else "Idle"
                },
        ) {
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val c = if (enabled || recording) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.5f)
                Icon(if (recording) AppIcons.stop(c) else AppIcons.mic(c), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (recording) "Stop" else "Record", style = MaterialTheme.typography.labelLarge, color = c)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageSheet(state: SampleUiState, actions: SampleActions) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val catalog = remember { Language.catalog() }
    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) catalog
        else catalog.filter {
            it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                it.code.lowercase().contains(q) || it.bcp47.lowercase().contains(q) || it.baseCode.lowercase().contains(q)
        }
    }
    ModalBottomSheet(
        onDismissRequest = actions.onDismissLanguageSheet,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Text("Language", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(12.dp))
            SearchField(query, { query = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("language_list")) {
                item(key = "auto") {
                    ChoiceRow(
                        title = "Automatic",
                        subtitle = "Detect the spoken language",
                        selected = state.language == Language.AUTO,
                        onClick = { actions.onSelectLanguage(Language.AUTO) },
                        tag = "language_row_auto",
                    )
                }
                item(key = "all") {
                    Text(
                        "ALL LANGUAGES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                }
                items(filtered, key = { it.code }) { info ->
                    val size = state.packSizes[info.packId]
                    val installed = state.installedPacks.contains(info.packId)
                    val subtitle = buildString {
                        append(info.displayName)
                        append(" · ")
                        append(info.bcp47)
                        if (size != null) { append(" · "); append(formatBytes(size)) }
                        if (installed) append(" · Installed")
                    }
                    ChoiceRow(
                        title = info.nativeName,
                        subtitle = subtitle,
                        selected = state.language.code.equals(info.code, ignoreCase = true) && state.language != Language.AUTO,
                        onClick = { actions.onSelectLanguage(Language.of(info.code)) },
                        tag = "language_row_${info.code}",
                        rtlTitle = isRtlText(info.nativeName),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.search(cs.onSurfaceVariant), null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.weight(1f).testTag("language_search").semantics { contentDescription = "Search languages" },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text("Search languages", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            Icon(
                AppIcons.close(cs.onSurfaceVariant),
                contentDescription = "Clear search",
                modifier = Modifier.size(18.dp).clickable { onValueChange("") },
            )
        }
    }
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, tag: String, rtlTitle: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.Button)
            .padding(vertical = 10.dp, horizontal = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (rtlTitle) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        if (selected) Icon(AppIcons.check(cs.primary), contentDescription = "Selected", modifier = Modifier.size(20.dp))
        else Spacer(Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(state: SampleUiState, actions: SampleActions) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = actions.onDismissSettings,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            SettingSwitch("Paragraph formatting", "Line and paragraph breaks in long text", state.settings.paragraphing, actions.onToggleParagraphing, "switch_paragraphing")
            SettingSwitch("Low CPU mode", "Lighter live recognition on slower devices", state.settings.lowCpu, actions.onToggleLowCpu, "switch_lowcpu")
            SettingStepper(
                title = "Beam width",
                subtitle = "Full-context search width",
                valueText = if (state.settings.beamWidth == 0) "Default" else state.settings.beamWidth.toString(),
                canMinus = state.settings.beamWidth > 0,
                canPlus = state.settings.beamWidth < 8,
                onMinus = { actions.onSetBeam((state.settings.beamWidth - 1).coerceAtLeast(0)) },
                onPlus = { actions.onSetBeam((state.settings.beamWidth + 1).coerceAtMost(8)) },
                tag = "beam",
            )
            SettingStepper(
                title = "Threads",
                subtitle = "Worker threads for inference",
                valueText = if (state.settings.threads == 0) "Auto" else state.settings.threads.toString(),
                canMinus = state.settings.threads > 0,
                canPlus = state.settings.threads < 8,
                onMinus = { actions.onSetThreads((state.settings.threads - 1).coerceAtLeast(0)) },
                onPlus = { actions.onSetThreads((state.settings.threads + 1).coerceAtMost(8)) },
                tag = "threads",
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(14.dp))
            Text("MODEL STORAGE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(
                "${state.cache.installedPacks} ${if (state.cache.installedPacks == 1) "pack" else "packs"} · ${formatBytes(state.cache.bytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("cache_info"),
            )
            TextButton(
                onClick = actions.onClearModels,
                enabled = state.cache.installedPacks > 0,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                modifier = Modifier.testTag("clear_models"),
            ) {
                Text(
                    "Clear downloaded models",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.cache.installedPacks > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "TinyASR · on-device speech recognition · engine v10",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("about_text"),
            )
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun SettingStepper(title: String, subtitle: String, valueText: String, canMinus: Boolean, canPlus: Boolean, onMinus: () -> Unit, onPlus: () -> Unit, tag: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onMinus, enabled = canMinus, modifier = Modifier.testTag("${tag}_minus").semantics { contentDescription = "Decrease $title" }) {
            Icon(AppIcons.minus(if (canMinus) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)), null, modifier = Modifier.size(16.dp))
        }
        Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 58.dp).testTag("${tag}_value"))
        IconButton(onClick = onPlus, enabled = canPlus, modifier = Modifier.testTag("${tag}_plus").semantics { contentDescription = "Increase $title" }) {
            Icon(AppIcons.plus(if (canPlus) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)), null, modifier = Modifier.size(16.dp))
        }
    }
}
