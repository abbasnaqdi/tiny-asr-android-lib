package com.tinyasr.sample.ime

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.abs
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.TranslateLanguageInfo
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.ui.AppIcon
import com.tinyasr.sample.ui.AppIcons
import com.tinyasr.sample.ui.GboardKeyboardPalette
import com.tinyasr.sample.ui.gboardKeyboardPalette
import kotlinx.coroutines.delay

/** Actions dispatched by the stateless keyboard panel. */
data class ImePanelActions(
    val onKey: (String) -> Unit = {},
    val onBackspace: () -> Unit = {},
    val onSpace: () -> Unit = {},
    val onEnter: () -> Unit = {},
    val onMic: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onHide: () -> Unit = {},
    val onOpenApp: () -> Unit = {},
    val onSelectLanguage: (Language) -> Unit = {},
    val onTranslateToggle: () -> Unit = {},
    val onSelectTranslateTarget: (String?) -> Unit = {},
    val onToggleNumberRow: (Boolean) -> Unit = {},
    val onSelectTypingLayout: (ImeTypingLayout) -> Unit = {},
    val onSwitchKeyboard: () -> Unit = {},
    val onSuggestion: (String) -> Unit = {},
    val onPaste: () -> Unit = {},
    val onDeleteWord: () -> Unit = {},
    val onMoveCursor: (Int) -> Unit = {},
    val onCycleLanguage: () -> Unit = {},
)

private enum class ImePage { Letters, Numbers, Symbols, Emoji }
private enum class ShiftState { Off, Single, Caps }
private enum class ImeOverlay { None, VoiceLanguages, TranslateTargets, Options }

/** Gboard-style Compose keyboard: large ergonomic keys, optional top number row, English QWERTY +
 * Persian layouts with localized digits/punctuation/ZWNJ, numbers/symbols pages, shift/caps,
 * hold-to-delete backspace, prominent mic key, searchable voice-language picker for all 94 catalog
 * languages, optional speech translation (TinyTranslate) with searchable target picker, editor-action
 * aware Enter key, and a compact toolbar. No brand text and no transcript preview — dictated and
 * translated text goes only into the focused input field via InputConnection.
 */
private fun containsRtl(text: String): Boolean = text.any { it.code in 0x0590..0x08FF }

@Composable
fun VoiceImePanel(
    state: VoiceImeState,
    languages: List<LanguageInfo>,
    strings: ImeStrings,
    actions: ImePanelActions,
    translateLanguages: List<TranslateLanguageInfo> = emptyList(),
    translateCatalog: TinyTranslateCatalog? = null,
) {
    val kb = gboardKeyboardPalette()
    val cs = MaterialTheme.colorScheme
    val compactHeight = LocalConfiguration.current.screenHeightDp < 420
    var page by rememberSaveable { mutableStateOf(ImePage.Letters) }
    var layout by rememberSaveable { mutableStateOf(state.typingLayout) }
    var shiftMode by rememberSaveable { mutableStateOf(ShiftState.Off) }
    var overlay by rememberSaveable { mutableStateOf(ImeOverlay.None) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchLayout by rememberSaveable { mutableStateOf(ImeTypingLayout.English) }
    var autoCap by rememberSaveable { mutableStateOf(false) }
    var lastSpaceTap by rememberSaveable { mutableStateOf(false) }
    var pickerSearchMode by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.typingLayout) {
        if (layout != state.typingLayout) {
            layout = state.typingLayout
            shiftMode = ShiftState.Off
        }
    }
    LaunchedEffect(layout) { shiftMode = ShiftState.Off }
    LaunchedEffect(state.presentationRevision) {
        overlay = ImeOverlay.None
        query = ""
        pickerSearchMode = false
    }
    LaunchedEffect(state.inputKind, state.presentationRevision) {
        page = if (state.inputKind == ImeInputKind.Number || state.inputKind == ImeInputKind.Phone) ImePage.Numbers else ImePage.Letters
    }
    LaunchedEffect(state.listening, state.preparing, state.translating, state.presentationRevision) {
        if (state.listening || state.preparing || state.translating) overlay = ImeOverlay.None
        autoCap = false
        lastSpaceTap = false
    }

    val selectedLanguageInfo = if (state.language == Language.AUTO) null else {
        languages.firstOrNull { it.code.equals(state.language.code, ignoreCase = true) }
    }
    val autoDetected = if (state.language == Language.AUTO && state.detectedLanguage != null) {
        languages.firstOrNull { it.code.equals(state.detectedLanguage.code, ignoreCase = true) }?.nativeName
            ?: state.detectedLanguage.code.uppercase()
    } else null
    val voiceLanguageLabel = when {
        autoDetected != null -> strings.languageLabel(Language.AUTO) + " · " + autoDetected
        selectedLanguageInfo != null -> selectedLanguageInfo.nativeName
        else -> strings.languageLabel(state.language)
    }
    val voiceLanguageShortLabel = when {
        state.language == Language.AUTO -> strings.languageLabel(Language.AUTO)
        selectedLanguageInfo != null && state.language != Language.ENGLISH && state.language != Language.PERSIAN -> selectedLanguageInfo.code.uppercase()
        else -> voiceLanguageLabel
    }
    val effectiveSource = if (state.language == Language.AUTO) state.detectedLanguage else state.language
    val busy = state.listening || state.translating || state.preparing
    val micBusy = busy
    val quickKey = when (state.inputKind) {
        ImeInputKind.Email -> "@"
        ImeInputKind.Uri -> "/"
        else -> if (layout == ImeTypingLayout.Persian) "،" else ","
    }
    val openVoiceLanguages: () -> Unit = {
        overlay = ImeOverlay.VoiceLanguages
        query = ""
        pickerSearchMode = false
        searchLayout = ImeTypingLayout.English
    }
    val toggleLayout: () -> Unit = {
        val next = if (layout == ImeTypingLayout.English) ImeTypingLayout.Persian else ImeTypingLayout.English
        layout = next
        shiftMode = ShiftState.Off
        autoCap = false
        lastSpaceTap = false
        actions.onSelectTypingLayout(next)
    }
    val autoCapAllowed = layout == ImeTypingLayout.English && state.inputKind == ImeInputKind.Text
    // Gboard-style text helpers: sentence auto-capitalization and double-space → period.
    val effectiveActions = actions.copy(
        onKey = { text ->
            actions.onKey(text)
            lastSpaceTap = false
            if (autoCapAllowed) autoCap = text == "." || text == "!" || text == "?"
        },
        onBackspace = {
            actions.onBackspace()
            lastSpaceTap = false
            if (autoCapAllowed) autoCap = false
        },
        onSpace = {
            if (autoCapAllowed && lastSpaceTap) {
                actions.onBackspace()
                actions.onKey(".")
                lastSpaceTap = false
                autoCap = true
            } else {
                actions.onSpace()
                lastSpaceTap = autoCapAllowed
            }
        },
        onEnter = {
            actions.onEnter()
            lastSpaceTap = false
            if (autoCapAllowed) autoCap = true
        },
        onMic = {
            lastSpaceTap = false
            autoCap = false
            actions.onMic()
        },
        onClear = {
            lastSpaceTap = false
            autoCap = false
            actions.onClear()
        },
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .background(kb.background)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(top = 2.dp, bottom = 6.dp)
                .testTag("ime_panel"),
        ) {
            Column(Modifier.fillMaxWidth()) {
                if (overlay == ImeOverlay.None) {
                    KeyboardToolbar(
                        state = state,
                        strings = strings,
                        actions = effectiveActions,
                        translateLanguages = translateLanguages,
                        kb = kb,
                        errorColor = cs.error,
                        onOverlay = { next ->
                            val resolved = if (overlay == next) ImeOverlay.None else next
                            overlay = resolved
                            query = ""
                            if (resolved == ImeOverlay.VoiceLanguages || resolved == ImeOverlay.TranslateTargets) {
                                searchLayout = ImeTypingLayout.English
                                pickerSearchMode = false
                            }
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                }
                when (overlay) {
                    ImeOverlay.VoiceLanguages -> {
                        VoiceLanguagePicker(
                            languages = languages,
                            selected = state.language,
                            query = query,
                            searchMode = pickerSearchMode,
                            onStartSearch = { pickerSearchMode = true },
                            strings = strings,
                            kb = kb,
                            compactHeight = compactHeight,
                            onSelect = { lang -> actions.onSelectLanguage(lang); overlay = ImeOverlay.None; query = ""; pickerSearchMode = false },
                            onClose = { overlay = ImeOverlay.None; query = ""; pickerSearchMode = false },
                            onClear = { query = ""; pickerSearchMode = false },
                        )
                        if (pickerSearchMode) {
                            SearchKeypad(
                                layout = searchLayout,
                                onToggleLayout = { searchLayout = if (searchLayout == ImeTypingLayout.English) ImeTypingLayout.Persian else ImeTypingLayout.English },
                                onKey = { query = appendSearchQuery(query, it) },
                                onBackspace = { query = dropLastCodePoint(query) },
                                onDone = { overlay = ImeOverlay.None; query = ""; pickerSearchMode = false },
                                strings = strings,
                                kb = kb,
                                compactHeight = compactHeight,
                            )
                        }
                    }
                    ImeOverlay.TranslateTargets -> {
                        TranslateTargetPicker(
                            languages = translateLanguages,
                            selected = state.translateTarget,
                            resolvedTarget = state.resolvedTarget,
                            source = effectiveSource,
                            translateCatalog = translateCatalog,
                            query = query,
                            searchMode = pickerSearchMode,
                            onStartSearch = { pickerSearchMode = true },
                            strings = strings,
                            kb = kb,
                            compactHeight = compactHeight,
                            onSelect = { code -> actions.onSelectTranslateTarget(code); overlay = ImeOverlay.None; query = ""; pickerSearchMode = false },
                            onClose = { overlay = ImeOverlay.None; query = ""; pickerSearchMode = false },
                            onClear = { query = ""; pickerSearchMode = false },
                        )
                        if (pickerSearchMode) {
                            SearchKeypad(
                                layout = searchLayout,
                                onToggleLayout = { searchLayout = if (searchLayout == ImeTypingLayout.English) ImeTypingLayout.Persian else ImeTypingLayout.English },
                                onKey = { query = appendSearchQuery(query, it) },
                                onBackspace = { query = dropLastCodePoint(query) },
                                onDone = { overlay = ImeOverlay.None; query = ""; pickerSearchMode = false },
                                strings = strings,
                                kb = kb,
                                compactHeight = compactHeight,
                            )
                        }
                    }
                    ImeOverlay.Options -> KeyboardOptionsPanel(
                        state = state,
                        strings = strings,
                        actions = actions,
                        kb = kb,
                        languages = languages,
                        translateLanguages = translateLanguages,
                        compactHeight = compactHeight,
                        onClose = { overlay = ImeOverlay.None; query = "" },
                        onOpenLanguages = { overlay = ImeOverlay.VoiceLanguages; query = ""; pickerSearchMode = false; searchLayout = ImeTypingLayout.English },
                        onOpenTranslateTargets = { overlay = ImeOverlay.TranslateTargets; query = ""; pickerSearchMode = false; searchLayout = ImeTypingLayout.English },
                        onSwitchKeyboard = {
                            overlay = ImeOverlay.None
                            actions.onSwitchKeyboard()
                        },
                    )
                    ImeOverlay.None -> {
                        val persian = layout == ImeTypingLayout.Persian
                        val spaceLabel = if (persian) strings.layoutPersian() else strings.layoutEnglish()
                        when (page) {
                            ImePage.Letters -> {
                                if (state.numberRow) {
                                    NumberRow(kb = kb, actions = effectiveActions, persian = persian)
                                    Spacer(Modifier.height(6.dp))
                                }
                                if (!persian) {
                                    val displayShift = if (shiftMode == ShiftState.Off && autoCapAllowed && autoCap) ShiftState.Single else shiftMode
                                    EnglishLayout(
                                        shiftMode = displayShift,
                                        strings = strings,
                                        actions = effectiveActions,
                                        kb = kb,
                                        spaceLabel = spaceLabel,
                                        micBusy = micBusy,
                                        editorAction = state.editorAction,
                                        quickKey = quickKey,
                                        onShift = {
                                            if (shiftMode == ShiftState.Off && autoCapAllowed && autoCap) {
                                                autoCap = false
                                            } else {
                                                shiftMode = when (shiftMode) {
                                                    ShiftState.Off -> ShiftState.Single
                                                    ShiftState.Single -> ShiftState.Caps
                                                    ShiftState.Caps -> ShiftState.Off
                                                }
                                            }
                                        },
                                        onLetter = { ch ->
                                            val upper = shiftMode != ShiftState.Off || (autoCapAllowed && autoCap)
                                            effectiveActions.onKey(if (upper) ch.uppercaseChar().toString() else ch.toString())
                                            if (shiftMode == ShiftState.Single) shiftMode = ShiftState.Off
                                        },
                                        onLayoutToggle = toggleLayout,
                                        onOpenLanguages = openVoiceLanguages,
                                        onEmoji = { page = ImePage.Emoji },
                                        onPage = { page = it },
                                    )
                                } else {
                                    PersianLayout(
                                        strings = strings,
                                        actions = effectiveActions,
                                        kb = kb,
                                        spaceLabel = spaceLabel,
                                        micBusy = micBusy,
                                        editorAction = state.editorAction,
                                        quickKey = quickKey,
                                        onLayoutToggle = toggleLayout,
                                        onOpenLanguages = openVoiceLanguages,
                                        onEmoji = { page = ImePage.Emoji },
                                        onPage = { page = it },
                                    )
                                }
                            }
                            ImePage.Numbers -> SymbolPage(
                                rows = if (persian) {
                                    listOf(
                                        "۱۲۳۴۵۶۷۸۹۰".map { it.toString() },
                                        "@#\$_&-+()/".map { it.toString() },
                                        listOf("؟", "؛", "،", "«", "»", "٪", "ـ"),
                                    )
                                } else {
                                    listOf(
                                        "1234567890".map { it.toString() },
                                        "@#\$_&-+()/".map { it.toString() },
                                        listOf("*", "\"", "'", ":", ";", "!", "?"),
                                    )
                                },
                                leftKey = "#+=",
                                onLeftKey = { page = ImePage.Symbols },
                                leftDesc = strings.symbols(),
                                onLetters = { page = ImePage.Letters },
                                onEmoji = { page = ImePage.Emoji },
                                persian = persian,
                                editorAction = state.editorAction,
                                strings = strings,
                                actions = effectiveActions,
                                kb = kb,
                                micBusy = micBusy,
                            )
                            ImePage.Symbols -> SymbolPage(
                                rows = if (persian) {
                                    listOf(
                                        listOf("٪", "×", "÷", "+", "-", "=", "*", "/", "^", "_"),
                                        listOf("«", "»", "“", "”", "„", "‹", "›", "|", "~", "•"),
                                        listOf("؟", "؛", "،", "٫", "٬", "\u200C", "!"),
                                    )
                                } else {
                                    listOf(
                                        listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "="),
                                        listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•"),
                                        listOf("`", "\"", "'", ":", ";", "!", "?"),
                                    )
                                },
                                leftKey = "123",
                                onLeftKey = { page = ImePage.Numbers },
                                leftDesc = strings.numbersKey(),
                                onLetters = { page = ImePage.Letters },
                                onEmoji = { page = ImePage.Emoji },
                                persian = persian,
                                editorAction = state.editorAction,
                                strings = strings,
                                actions = effectiveActions,
                                kb = kb,
                                micBusy = micBusy,
                            )
                            ImePage.Emoji -> EmojiPage(
                                strings = strings,
                                actions = effectiveActions,
                                kb = kb,
                                editorAction = state.editorAction,
                                onLetters = { page = ImePage.Letters },
                            )
                        }
                        BottomGutter(
                            strings = strings,
                            actions = effectiveActions,
                            kb = kb,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeyboardToolbar(
    state: VoiceImeState,
    strings: ImeStrings,
    actions: ImePanelActions,
    translateLanguages: List<TranslateLanguageInfo>,
    kb: GboardKeyboardPalette,
    errorColor: Color,
    onOverlay: (ImeOverlay) -> Unit,
) {
    val busy = state.listening || state.preparing || state.translating
    val statusColor = when {
        state.statusIsError -> errorColor
        busy || state.prefetching -> kb.accent
        else -> kb.subtleText
    }
    val showStatus = state.status.isNotEmpty() &&
        (busy || state.prefetching || state.statusIsError || state.permissionNeeded || (state.status != strings.statusIdle() && state.suggestions.isEmpty()))
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).background(kb.toolbar)) {
        val compact = maxWidth < 460.dp
        val veryCompact = maxWidth < 360.dp
        Row(
            Modifier.fillMaxSize().padding(horizontal = if (compact) 4.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                if (showStatus) {
                    Text(
                        state.status,
                        style = (if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium).copy(
                            textDirection = if (containsRtl(state.status)) TextDirection.Rtl else TextDirection.Ltr,
                        ),
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .testTag("ime_status")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                } else if (state.suggestions.isNotEmpty()) {
                    val rtlSuggestions = state.suggestions.any { containsRtl(it) }
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtlSuggestions) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        Row(
                            Modifier.fillMaxWidth().testTag("ime_suggestion_bar"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            state.suggestions.forEachIndexed { index, word ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button) { actions.onSuggestion(word) }
                                        .testTag("ime_suggestion_$index")
                                        .semantics { contentDescription = word; role = Role.Button },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        word,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            textDirection = if (containsRtl(word)) TextDirection.Rtl else TextDirection.Ltr,
                                        ),
                                        color = kb.keyText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (state.permissionNeeded) {
                ImeTextAction(
                    text = strings.openApp(),
                    onClick = actions.onOpenApp,
                    color = kb.accent,
                    tag = "ime_open_app_button",
                )
            }
            if (state.transcript.isNotBlank()) {
                ToolbarIconButton(
                    icon = if (state.copied) AppIcons.check(kb.accent) else AppIcons.copy(if (state.copied) kb.accent else kb.keyText),
                    contentDescription = if (state.copied) strings.copied() else strings.copy(),
                    tag = "ime_copy_button",
                    onClick = actions.onCopy,
                    tint = if (state.copied) kb.accent else kb.keyText,
                    compact = veryCompact,
                )
                ToolbarIconButton(
                    icon = AppIcons.close(kb.keyText),
                    contentDescription = strings.clear(),
                    tag = "ime_clear_button",
                    onClick = actions.onClear,
                    tint = kb.keyText,
                    compact = veryCompact,
                )
            }
            if (state.translationAvailable) {
                ToolbarIconButton(
                    icon = AppIcons.translate(if (state.translateEnabled) kb.accent else kb.keyText),
                    contentDescription = if (state.translateEnabled) strings.translateOnDesc() else strings.translateOffDesc(),
                    tag = "ime_translate_toggle",
                    onClick = actions.onTranslateToggle,
                    tint = if (state.translateEnabled) kb.accent else kb.keyText,
                    highlighted = state.translateEnabled,
                    highlightColor = kb.accent.copy(alpha = 0.14f),
                    compact = veryCompact,
                    iconSize = if (veryCompact) 21.dp else 24.dp,
                )
                if (state.translateEnabled) {
                    val targetCode = state.resolvedTarget?.code
                    val targetInfo = translateLanguages.firstOrNull { it.code == targetCode }
                    val label = if (compact) (targetCode?.uppercase() ?: strings.languageLabel(Language.AUTO))
                        else targetInfo?.nativeName ?: targetCode?.uppercase() ?: strings.languageLabel(Language.AUTO)
                    Row(
                        Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(kb.accent.copy(alpha = 0.14f))
                            .clickable(role = Role.Button) { onOverlay(ImeOverlay.TranslateTargets) }
                            .testTag("ime_translate_target_button")
                            .semantics {
                                contentDescription = strings.translateTargetButtonLabel()
                                role = Role.Button
                            }
                            .padding(horizontal = if (compact) 6.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        AppIcon(AppIcons.globe(kb.accent), kb.accent, Modifier.size(14.dp))
                        Text(
                            label,
                            style = (if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium).copy(
                                textDirection = if (containsRtl(label)) TextDirection.Rtl else TextDirection.Ltr,
                            ),
                            color = kb.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = if (compact) 38.dp else 58.dp),
                        )
                    }
                }
            }
            ToolbarIconButton(
                icon = AppIcons.sliders(kb.keyText),
                contentDescription = strings.options(),
                tag = "ime_options_button",
                onClick = { onOverlay(ImeOverlay.Options) },
                tint = kb.keyText,
                compact = veryCompact,
            )
            ToolbarMicButton(state = state, strings = strings, kb = kb, onClick = actions.onMic)
        }
    }
}

@Composable
private fun ToolbarMicButton(state: VoiceImeState, strings: ImeStrings, kb: GboardKeyboardPalette, onClick: () -> Unit) {
    val view = LocalView.current
    val busy = state.listening || state.preparing || state.translating
    val desc = if (busy) strings.micStop() else strings.micStart()
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (busy) kb.accent else kb.accent.copy(alpha = 0.14f))
            .clickable(role = Role.Button) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
            .testTag("ime_mic_button")
            .semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(
            if (busy) AppIcons.stop(kb.onAccent) else AppIcons.mic(kb.accent),
            if (busy) kb.onAccent else kb.accent,
            Modifier.size(22.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BottomGutter(
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    actions.onHide()
                }
                .testTag("ime_hide_button")
                .semantics { contentDescription = strings.hide(); role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(AppIcons.chevronDown(kb.subtleText), kb.subtleText, Modifier.size(21.dp))
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    actions.onSwitchKeyboard()
                }
                .testTag("ime_switch_keyboard_button")
                .semantics { contentDescription = strings.switchKeyboard(); role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(AppIcons.keyboard(kb.subtleText), kb.subtleText, Modifier.size(21.dp))
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    tag: String,
    onClick: () -> Unit,
    tint: Color,
    highlighted: Boolean = false,
    highlightColor: Color = Color.Transparent,
    compact: Boolean = false,
    iconSize: Dp = if (compact) 20.dp else 22.dp,
) {
    Box(
        Modifier
            .size(if (compact) 34.dp else 40.dp)
            .clip(CircleShape)
            .background(if (highlighted) highlightColor else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, tint, Modifier.size(iconSize))
    }
}

@Composable
private fun ImeTextAction(
    text: String,
    onClick: () -> Unit,
    color: Color,
    tag: String,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .semantics { contentDescription = text; role = Role.Button }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun NumberRow(kb: GboardKeyboardPalette, actions: ImePanelActions, persian: Boolean = false) {
    val view = LocalView.current
    val latin = "1234567890"
    val persianDigits = "۱۲۳۴۵۶۷۸۹۰"
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((i, digit) in latin.withIndex()) {
            val shown = if (persian) persianDigits[i].toString() else digit.toString()
            Box(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(kb.key)
                    .clickable(role = Role.Button) {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        actions.onKey(shown)
                    }
                    .testTag("ime_number_$digit")
                    .semantics { contentDescription = shown; role = Role.Button },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    shown,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 20.sp),
                    color = kb.keyText,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun normalizeSearchText(value: String): String = value.trim().lowercase()
    .replace('ي', 'ی')
    .replace('ك', 'ک')
    .replace('\u200c', ' ')
    .replace(Regex("\\s+"), " ")

private fun appendSearchQuery(query: String, value: String): String = query + value

private fun dropLastCodePoint(value: String): String {
    if (value.isEmpty()) return value
    val cp = value.codePointBefore(value.length)
    return value.substring(0, value.length - Character.charCount(cp))
}

@Composable
private fun VoiceLanguagePicker(
    languages: List<LanguageInfo>,
    selected: Language,
    query: String,
    searchMode: Boolean,
    onStartSearch: () -> Unit,
    strings: ImeStrings,
    kb: GboardKeyboardPalette,
    compactHeight: Boolean,
    onSelect: (Language) -> Unit,
    onClose: () -> Unit,
    onClear: () -> Unit,
) {
    val filtered = remember(query, languages) {
        val q = normalizeSearchText(query)
        if (q.isEmpty()) {
            val pinned = listOfNotNull(languages.firstOrNull { it.code == "en" }, languages.firstOrNull { it.code == "fa" })
            val pinnedCodes = pinned.map { it.code }.toSet()
            pinned + languages.filter { it.code !in pinnedCodes }
        } else {
            languages.filter {
                normalizeSearchText(it.displayName).contains(q) || normalizeSearchText(it.nativeName).contains(q) ||
                    normalizeSearchText(it.code).contains(q) || normalizeSearchText(it.bcp47).contains(q) ||
                    (strings.localizedName(it.bcp47)?.let { n -> normalizeSearchText(n).contains(q) } == true)
            }
        }
    }
    PickerScaffold(
        title = strings.languageTitle(),
        query = query,
        onClear = onClear,
        onClose = onClose,
        placeholder = strings.searchLanguages(),
        tag = "ime_language_picker",
        strings = strings,
        kb = kb,
        compactHeight = compactHeight,
        searchMode = searchMode,
        onStartSearch = onStartSearch,
    ) {
        if (query.isEmpty() && !searchMode) item(key = "auto") {
            PickerRow(
                title = strings.automaticTitle(),
                subtitle = strings.languageLabel(Language.AUTO),
                selected = selected == Language.AUTO,
                onClick = { onSelect(Language.AUTO) },
                tag = "ime_language_auto",
                kb = kb,
            )
        }
        if (filtered.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isEmpty()) strings.searchLanguages() else strings.noLanguagesFound(),
                        style = MaterialTheme.typography.labelMedium,
                        color = kb.subtleText,
                        modifier = Modifier.testTag(if (query.isEmpty()) "ime_search_hint" else "ime_language_empty"),
                    )
                }
            }
        }
        items(filtered, key = { it.code }) { info ->
            PickerRow(
                title = info.nativeName,
                subtitle = info.displayName + " · " + info.bcp47,
                selected = selected.code.equals(info.code, ignoreCase = true) && selected != Language.AUTO,
                onClick = { onSelect(Language.of(info.code)) },
                tag = "ime_language_${info.code}",
                kb = kb,
                rtl = Transcript.isRtl(info.nativeName),
            )
        }
    }
}

@Composable
private fun TranslateTargetPicker(
    languages: List<TranslateLanguageInfo>,
    selected: Language?,
    resolvedTarget: Language?,
    source: Language?,
    translateCatalog: TinyTranslateCatalog?,
    query: String,
    searchMode: Boolean,
    onStartSearch: () -> Unit,
    strings: ImeStrings,
    kb: GboardKeyboardPalette,
    compactHeight: Boolean,
    onSelect: (String?) -> Unit,
    onClose: () -> Unit,
    onClear: () -> Unit,
) {
    val supported = remember(source, languages, translateCatalog) {
        if (source == null || translateCatalog == null) languages
        else languages.filter { translateCatalog.resolvePair(source, Language.of(it.code)) != null }
    }
    val filtered = remember(query, supported) {
        val q = normalizeSearchText(query)
        if (q.isEmpty()) {
            val pinned = listOfNotNull(supported.firstOrNull { it.code == "en" }, supported.firstOrNull { it.code == "fa" })
            val pinnedCodes = pinned.map { it.code }.toSet()
            pinned + supported.filter { it.code !in pinnedCodes }
        } else {
            supported.filter {
                normalizeSearchText(it.displayName).contains(q) || normalizeSearchText(it.nativeName).contains(q) ||
                    normalizeSearchText(it.code).contains(q) || it.aliases.any { a -> normalizeSearchText(a).contains(q) } ||
                    (strings.localizedName(it.bcp47)?.let { n -> normalizeSearchText(n).contains(q) } == true)
            }
        }
    }
    PickerScaffold(
        title = strings.translateTargetTitle(),
        query = query,
        onClear = onClear,
        onClose = onClose,
        placeholder = strings.searchLanguages(),
        tag = "ime_translate_target_picker",
        strings = strings,
        kb = kb,
        compactHeight = compactHeight,
        searchMode = searchMode,
        onStartSearch = onStartSearch,
    ) {
        if (query.isEmpty() && !searchMode) item(key = "auto") {
            val autoSub = resolvedTarget?.let { code ->
                languages.firstOrNull { it.code == code.code }?.nativeName ?: code.code.uppercase()
            } ?: strings.translateAutoTarget()
            PickerRow(
                title = strings.translateAutoTarget(),
                subtitle = autoSub,
                selected = selected == null,
                onClick = { onSelect(null) },
                tag = "ime_translate_target_auto",
                kb = kb,
            )
        }
        if (filtered.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isEmpty()) strings.searchLanguages() else strings.noLanguagesFound(),
                        style = MaterialTheme.typography.labelMedium,
                        color = kb.subtleText,
                        modifier = Modifier.testTag(if (query.isEmpty()) "ime_search_hint" else "ime_translate_target_empty"),
                    )
                }
            }
        }
        items(filtered, key = { it.code }) { info ->
            PickerRow(
                title = info.nativeName,
                subtitle = info.displayName + " · " + info.bcp47,
                selected = selected?.code == info.code,
                onClick = { onSelect(info.code) },
                tag = "ime_translate_target_${info.code}",
                kb = kb,
                rtl = Transcript.isRtl(info.nativeName),
            )
        }
    }
}

@Composable
private fun PickerScaffold(
    title: String,
    query: String,
    onClear: () -> Unit,
    onClose: () -> Unit,
    placeholder: String,
    tag: String,
    strings: ImeStrings,
    kb: GboardKeyboardPalette,
    compactHeight: Boolean,
    searchMode: Boolean,
    onStartSearch: () -> Unit,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(kb.background)
            .padding(horizontal = 8.dp)
            .testTag(tag),
    ) {
        Row(
            Modifier.fillMaxWidth().height(if (compactHeight) 34.dp else 36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = kb.keyText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.85f).padding(start = 4.dp),
            )
            Spacer(Modifier.width(4.dp))
            Row(
                Modifier
                    .weight(1.35f)
                    .height(if (compactHeight) 30.dp else 32.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(kb.key)
                    .padding(start = 4.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(enabled = !searchMode, role = Role.Button, onClick = onStartSearch)
                        .testTag(if (tag == "ime_language_picker") "ime_language_search" else "ime_translate_target_search")
                        .semantics {
                            contentDescription = if (query.isEmpty()) placeholder else query
                            role = Role.Button
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(AppIcons.search(kb.subtleText), kb.subtleText, Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        if (query.isEmpty()) {
                            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = kb.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text(query, style = MaterialTheme.typography.bodyMedium, color = kb.keyText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (query.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onClear)
                            .testTag("ime_search_clear")
                            .semantics { contentDescription = strings.clear(); role = Role.Button },
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(AppIcons.close(kb.subtleText), kb.subtleText, Modifier.size(16.dp))
                    }
                }
            }
            Spacer(Modifier.width(2.dp))
            ToolbarIconButton(
                icon = AppIcons.close(kb.keyText),
                contentDescription = strings.close(),
                tag = "ime_picker_close",
                onClick = onClose,
                tint = kb.keyText,
                compact = true,
            )
        }
        LazyColumn(
            Modifier.fillMaxWidth().height(
                when {
                    searchMode -> if (compactHeight) 46.dp else 88.dp
                    compactHeight -> 92.dp
                    else -> 196.dp
                }
            ),
            content = content,
        )
    }
}

@Composable
private fun SearchKeypad(
    layout: ImeTypingLayout,
    onToggleLayout: () -> Unit,
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onDone: () -> Unit,
    strings: ImeStrings,
    kb: GboardKeyboardPalette,
    compactHeight: Boolean,
) {
    val rows = if (layout == ImeTypingLayout.English) {
        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    } else {
        listOf("ضصثقفغعهخحجچ", "شسیبلاتنمکگ", "ظطزرذدپوژ")
    }
    val keyHeight = if (compactHeight) 30.dp else 34.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in rows.dropLast(1)) {
            KeyRow {
                for (ch in row) {
                    ImeKey(
                        label = ch.toString(),
                        modifier = Modifier.weight(1f),
                        kb = kb,
                        textSize = if (compactHeight) 16f else 18f,
                        height = keyHeight,
                        onClick = { onKey(ch.toString()) },
                        tag = "ime_search_key_$ch",
                    )
                }
            }
        }
        KeyRow {
            ImeKey(
                label = if (layout == ImeTypingLayout.English) "فا" else "EN",
                modifier = Modifier.weight(1.2f),
                contentDescription = strings.switchLayout(),
                kb = kb,
                special = true,
                textSize = 16f,
                height = keyHeight,
                onClick = onToggleLayout,
                tag = "ime_search_layout_key",
            )
            for (ch in rows.last()) {
                ImeKey(
                    label = ch.toString(),
                    modifier = Modifier.weight(1f),
                    kb = kb,
                    textSize = if (compactHeight) 16f else 18f,
                    height = keyHeight,
                    onClick = { onKey(ch.toString()) },
                    tag = "ime_search_key_$ch",
                )
            }
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.4f),
                kb = kb,
                onClick = onBackspace,
                tag = "ime_search_backspace",
                height = keyHeight,
            )
        }
    }
}

@Composable
private fun PickerRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    kb: GboardKeyboardPalette,
    rtl: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) kb.accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .semantics {
                role = Role.Button
                this.selected = selected
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
                color = if (selected) kb.accent else kb.keyText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (rtl) TextAlign.End else TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = kb.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (rtl) TextAlign.End else TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (selected) AppIcon(AppIcons.check(kb.accent), kb.accent, Modifier.size(20.dp))
    }
}

@Composable
private fun KeyboardOptionsPanel(
    state: VoiceImeState,
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    languages: List<LanguageInfo>,
    translateLanguages: List<TranslateLanguageInfo>,
    compactHeight: Boolean,
    onClose: () -> Unit,
    onOpenLanguages: () -> Unit,
    onOpenTranslateTargets: () -> Unit,
    onSwitchKeyboard: () -> Unit,
) {
    val languageValue = if (state.language == Language.AUTO) strings.languageLabel(Language.AUTO)
    else languages.firstOrNull { it.code.equals(state.language.code, true) }?.nativeName ?: strings.languageLabel(state.language)
    val targetValue = state.resolvedTarget?.let { code ->
        translateLanguages.firstOrNull { it.code == code.code }?.nativeName ?: code.code.uppercase()
    } ?: strings.translateAutoTarget()
    Column(
        Modifier
            .fillMaxWidth()
            .background(kb.background)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("ime_options_panel"),
    ) {
        Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                strings.keyboardOptionsTitle(),
                style = MaterialTheme.typography.titleMedium,
                color = kb.keyText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            ToolbarIconButton(
                icon = AppIcons.close(kb.keyText),
                contentDescription = strings.close(),
                tag = "ime_options_close",
                onClick = onClose,
                tint = kb.keyText,
                compact = true,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = if (compactHeight) 150.dp else 230.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(kb.key)
                .verticalScroll(rememberScrollState())
                .padding(4.dp),
        ) {
            OptionToggleRow(
                title = strings.numberRow(),
                checked = state.numberRow,
                onCheckedChange = actions.onToggleNumberRow,
                tag = "ime_number_row_toggle",
                kb = kb,
            )
            if (state.translationAvailable) {
                OptionToggleRow(
                    title = strings.translate(),
                    checked = state.translateEnabled,
                    onCheckedChange = { actions.onTranslateToggle() },
                    tag = "ime_translate_switch",
                    kb = kb,
                )
                if (state.translateEnabled) {
                    OptionLinkRow(
                        title = strings.translateTargetTitle(),
                        value = targetValue,
                        tag = "ime_options_translate_target",
                        kb = kb,
                        icon = AppIcons.translate(kb.subtleText),
                        onClick = onOpenTranslateTargets,
                    )
                }
            }
            OptionLinkRow(
                title = strings.languageButtonLabel(),
                value = languageValue,
                tag = "ime_options_language",
                kb = kb,
                icon = AppIcons.globe(kb.subtleText),
                onClick = onOpenLanguages,
            )
            OptionLinkRow(
                title = strings.switchKeyboard(),
                value = "",
                tag = "ime_options_switch_keyboard",
                kb = kb,
                icon = AppIcons.keyboard(kb.subtleText),
                onClick = onSwitchKeyboard,
            )
            OptionLinkRow(
                title = strings.paste(),
                value = "",
                tag = "ime_options_paste",
                kb = kb,
                icon = AppIcons.copy(kb.subtleText),
                onClick = actions.onPaste,
            )
        }
    }
}

@Composable
private fun OptionToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
    kb: GboardKeyboardPalette,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .testTag(tag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = kb.keyText, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(width = 46.dp, height = 28.dp)
                .clip(CircleShape)
                .background(if (checked) kb.accent else kb.subtleText.copy(alpha = 0.45f))
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun OptionLinkRow(
    title: String,
    value: String,
    tag: String,
    kb: GboardKeyboardPalette,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AppIcon(icon, kb.subtleText, Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = MaterialTheme.typography.bodyMedium, color = kb.keyText, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(
                value,
                style = MaterialTheme.typography.labelMedium.copy(
                    textDirection = if (containsRtl(value)) TextDirection.Rtl else TextDirection.Ltr,
                ),
                color = kb.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(4.dp))
        }
        AppIcon(AppIcons.chevronRight(kb.subtleText), kb.subtleText, Modifier.size(18.dp))
    }
}

private fun editorEnterIcon(action: ImeEditorAction, color: Color): ImageVector = when (action) {
    ImeEditorAction.Search -> AppIcons.search(color)
    ImeEditorAction.Done -> AppIcons.check(color)
    ImeEditorAction.Send -> AppIcons.send(color)
    else -> AppIcons.enter(color)
}

private fun editorEnterDescription(action: ImeEditorAction, strings: ImeStrings): String = when (action) {
    ImeEditorAction.Search -> strings.actionSearch()
    ImeEditorAction.Send -> strings.actionSend()
    ImeEditorAction.Next -> strings.actionNext()
    ImeEditorAction.Done -> strings.actionDone()
    ImeEditorAction.Go -> strings.actionGo()
    ImeEditorAction.Previous -> strings.actionPrevious()
    else -> strings.enter()
}

@Composable
private fun EnglishLayout(
    shiftMode: ShiftState,
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    spaceLabel: String,
    micBusy: Boolean,
    editorAction: ImeEditorAction,
    quickKey: String,
    onShift: () -> Unit,
    onLetter: (Char) -> Unit,
    onLayoutToggle: () -> Unit,
    onOpenLanguages: () -> Unit,
    onEmoji: () -> Unit,
    onPage: (ImePage) -> Unit,
) {
    val shifted = shiftMode != ShiftState.Off
    Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LetterKeys("qwertyuiop", shifted, kb, onLetter, actions)
        LetterKeys("asdfghjkl", shifted, kb, onLetter, actions)
        KeyRow {
            ImeIconKey(
                icon = AppIcons.shift(if (shifted) kb.accent else kb.keyText),
                contentDescription = if (shiftMode == ShiftState.Caps) strings.capsLock() else strings.shift(),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                special = true,
                tint = if (shifted) kb.accent else kb.keyText,
                showDot = shiftMode == ShiftState.Caps,
                onClick = onShift,
                tag = "ime_shift_key",
            )
            for (ch in "zxcvbnm") {
                ImeKey(
                    label = if (shifted) ch.uppercaseChar().toString() else ch.toString(),
                    modifier = Modifier.weight(1f),
                    kb = kb,
                    alternates = ENGLISH_ALTS[ch].orEmpty(),
                    onAlternate = { alt -> actions.onKey(alt) },
                    onClick = { onLetter(ch) },
                    tag = "ime_key_$ch",
                )
            }
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                onClick = actions.onBackspace,
                onDeleteWord = actions.onDeleteWord,
                tag = "ime_backspace_key",
            )
        }
        BottomRow(
            strings = strings,
            actions = actions,
            kb = kb,
            onLayoutToggle = onLayoutToggle,
            onOpenLanguages = onOpenLanguages,
            onEmoji = onEmoji,
            page = onPage,
            micBusy = micBusy,
            editorAction = editorAction,
            commaLabel = quickKey,
            periodLabel = ".",
            spaceLabel = spaceLabel,
        )
    }
}

private val ENGLISH_ALTS: Map<Char, List<String>> = mapOf(
    'q' to listOf("1"), 'w' to listOf("2"), 'e' to listOf("3"), 'r' to listOf("4"), 't' to listOf("5"),
    'y' to listOf("6"), 'u' to listOf("7"), 'i' to listOf("8"), 'o' to listOf("9"), 'p' to listOf("0"),
    'a' to listOf("@"), 's' to listOf("#"), 'd' to listOf("$"), 'f' to listOf("%"), 'g' to listOf("&"),
    'h' to listOf("*"), 'j' to listOf("("), 'k' to listOf(")"), 'l' to listOf("/"),
    'z' to listOf("-"), 'x' to listOf("_"), 'c' to listOf(":"), 'v' to listOf(";"),
    'b' to listOf("!"), 'n' to listOf("?"), 'm' to listOf("'"),
)

private val PERSIAN_ALTS: Map<Char, List<String>> = mapOf(
    'ا' to listOf("آ", "أ", "إ"), 'ه' to listOf("ة"), 'ی' to listOf("ي"), 'ک' to listOf("ك"),
    'و' to listOf("ؤ"), 'ز' to listOf("ژ"), 'پ' to listOf("پ"),
)

@Composable
private fun LetterKeys(row: String, shifted: Boolean, kb: GboardKeyboardPalette, onLetter: (Char) -> Unit, actions: ImePanelActions) {
    KeyRow {
        for (ch in row) {
            val label = if (shifted) ch.uppercaseChar().toString() else ch.toString()
            ImeKey(
                label = label,
                modifier = Modifier.weight(1f),
                kb = kb,
                alternates = ENGLISH_ALTS[ch].orEmpty(),
                onAlternate = { alt -> actions.onKey(alt) },
                onClick = { onLetter(ch) },
                tag = "ime_key_$ch",
            )
        }
    }
}

@Composable
private fun PersianLayout(
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    spaceLabel: String,
    micBusy: Boolean,
    editorAction: ImeEditorAction,
    quickKey: String,
    onLayoutToggle: () -> Unit,
    onOpenLanguages: () -> Unit,
    onEmoji: () -> Unit,
    onPage: (ImePage) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in listOf("ضصثقفغعهخحج", "شسیبلاتنمکگ")) {
            KeyRow {
                for (ch in row) {
                    ImeKey(
                        label = ch.toString(),
                        modifier = Modifier.weight(1f),
                        kb = kb,
                        alternates = PERSIAN_ALTS[ch].orEmpty(),
                        onAlternate = { alt -> actions.onKey(alt) },
                        onClick = { actions.onKey(ch.toString()) },
                        tag = "ime_key_$ch",
                    )
                }
            }
        }
        KeyRow {
            for (ch in "ظطژزرذدپوچ") {
                ImeKey(
                    label = ch.toString(),
                    modifier = Modifier.weight(1f),
                    kb = kb,
                    alternates = PERSIAN_ALTS[ch].orEmpty(),
                    onAlternate = { alt -> actions.onKey(alt) },
                    onClick = { actions.onKey(ch.toString()) },
                )
            }
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                onClick = actions.onBackspace,
                onDeleteWord = actions.onDeleteWord,
                tag = "ime_backspace_key",
            )
        }
        BottomRow(
            strings = strings,
            actions = actions,
            kb = kb,
            onLayoutToggle = onLayoutToggle,
            onOpenLanguages = onOpenLanguages,
            onEmoji = onEmoji,
            page = onPage,
            micBusy = micBusy,
            editorAction = editorAction,
            commaLabel = quickKey,
            periodLabel = ".",
            spaceLabel = spaceLabel,
        )
    }
}

@Composable
private fun SymbolPage(
    rows: List<List<String>>,
    leftKey: String,
    onLeftKey: () -> Unit,
    leftDesc: String,
    onLetters: () -> Unit,
    onEmoji: () -> Unit,
    persian: Boolean,
    editorAction: ImeEditorAction,
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    micBusy: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in rows.dropLast(1)) {
            KeyRow {
                for (label in row) {
                    val zwnj = label == "\u200C"
                    ImeKey(
                        label = if (zwnj) "ZWNJ" else label,
                        modifier = Modifier.weight(1f),
                        contentDescription = if (zwnj) strings.zwnj() else null,
                        kb = kb,
                        textSize = if (zwnj) 13f else 21f,
                        onClick = { actions.onKey(label) },
                        tag = if (zwnj) "ime_zwnj_key" else null,
                    )
                }
            }
        }
        KeyRow {
            ImeKey(
                label = leftKey,
                modifier = Modifier.weight(1.5f),
                contentDescription = leftDesc,
                kb = kb,
                special = true,
                onClick = onLeftKey,
                tag = "ime_page_toggle",
            )
            for (label in rows.last()) {
                val zwnj = label == "\u200C"
                ImeKey(
                    label = if (zwnj) "ZWNJ" else label,
                    modifier = Modifier.weight(1f),
                    contentDescription = if (zwnj) strings.zwnj() else null,
                    kb = kb,
                    textSize = if (zwnj) 13f else 21f,
                    onClick = { actions.onKey(label) },
                    tag = if (zwnj) "ime_zwnj_key" else "ime_symbol_key_$label",
                )
            }
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.35f),
                kb = kb,
                onClick = actions.onBackspace,
                onDeleteWord = actions.onDeleteWord,
                tag = "ime_backspace_key",
            )
        }
        KeyRow {
            ImeKey(
                label = if (persian) "فا" else "ABC",
                modifier = Modifier.weight(1.45f),
                contentDescription = strings.letters(),
                kb = kb,
                special = true,
                onClick = onLetters,
                tag = "ime_letters_key",
            )
            ImeIconKey(
                icon = AppIcons.emoji(kb.keyText),
                contentDescription = strings.emoji(),
                modifier = Modifier.weight(1.0f),
                kb = kb,
                onClick = onEmoji,
                tag = "ime_emoji_button",
            )
            ImeSpaceBar(
                modifier = Modifier.weight(2.6f),
                label = " ",
                contentDescription = strings.space(),
                kb = kb,
                actions = actions,
                tag = "ime_space_key",
            )
            ImeIconKey(
                icon = editorEnterIcon(editorAction, kb.onAccent),
                contentDescription = editorEnterDescription(editorAction, strings),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                primary = true,
                onClick = actions.onEnter,
                tag = "ime_enter_key",
            )
        }
    }
}

@Composable
private fun BottomRow(
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    onLayoutToggle: () -> Unit,
    onOpenLanguages: () -> Unit,
    onEmoji: () -> Unit,
    page: (ImePage) -> Unit,
    micBusy: Boolean,
    editorAction: ImeEditorAction,
    commaLabel: String,
    periodLabel: String,
    spaceLabel: String,
) {
    val persian = commaLabel == "،"
    KeyRow {
        ImeKey(
            label = if (persian) "?۱۲۳" else "?123",
            modifier = Modifier.weight(1.25f),
            contentDescription = strings.numbersKey(),
            kb = kb,
            special = true,
            textSize = 15f,
            corner = 24.dp,
            onClick = { page(ImePage.Numbers) },
            tag = "ime_page_toggle",
        )
        ImeKey(
            label = commaLabel,
            modifier = Modifier.weight(0.75f),
            kb = kb,
            textSize = 20f,
            alternates = if (commaLabel == "،") listOf("؛", ":") else listOf(";", ":"),
            onAlternate = { actions.onKey(it) },
            onClick = { actions.onKey(commaLabel) },
        )
        ImeIconKey(
            icon = AppIcons.emoji(kb.specialKeyText),
            contentDescription = strings.emoji(),
            modifier = Modifier.weight(0.95f),
            kb = kb,
            special = true,
            onClick = onEmoji,
            tag = "ime_bottom_emoji_key",
        )
        ImeIconKey(
            icon = AppIcons.globe(kb.keyText),
            contentDescription = strings.switchLayout(),
            modifier = Modifier.weight(1.0f),
            kb = kb,
            tint = kb.keyText,
            onLongClick = onOpenLanguages,
            onClick = onLayoutToggle,
            tag = "ime_layout_key",
        )
        ImeSpaceBar(
            modifier = Modifier.weight(2.7f),
            label = spaceLabel,
            contentDescription = strings.space(),
            kb = kb,
            actions = actions,
            textSize = 13.5f,
            subtle = true,
            corner = 24.dp,
            tag = "ime_space_key",
        )
        ImeKey(
            label = periodLabel,
            modifier = Modifier.weight(0.75f),
            kb = kb,
            textSize = 20f,
            alternates = listOf("...", "!", "?"),
            onAlternate = { actions.onKey(it) },
            onClick = { actions.onKey(periodLabel) },
        )
        ImeIconKey(
            icon = editorEnterIcon(editorAction, kb.onAccent),
            contentDescription = editorEnterDescription(editorAction, strings),
            modifier = Modifier.weight(1.2f),
            kb = kb,
            primary = true,
            corner = 24.dp,
            onClick = actions.onEnter,
            tag = "ime_enter_key",
        )
    }
}

private data class EmojiCategory(val label: String, val emojis: List<String>)

private val EMOJI_CATEGORIES = listOf(
    EmojiCategory("Smileys", listOf(
        "😀","😃","😄","😁","😆","😅","😂","🤣","🥲","😊","😇","🙂","🙃","😉","😌","😍","🥰","😘","😗","😙",
        "😚","😋","😛","😝","😜","🤪","🤨","🧐","🤓","😎","🥸","🤩","🥳","😏","😒","😞","😔","😟","😕","🙁",
        "☹️","😣","😖","😫","😩","🥺","😢","😭","😤","😠","😡","🤬","🤯","😳","🥵","🥶","😱","😨","😰","😥",
        "😓","🤗","🤔","🤭","🤫","🤥","😶","😐","😑","😬","🙄","😯","😦","😧","😮","😲","🥱","😴","🤤","😪",
        "😵","🤐","🥴","🤢","🤮","🤧","😷","🤒","🤕","🤑","🤠","😈","👿","👹","👺","🤡","💩","👻","💀","👽",
    )),
    EmojiCategory("People", listOf(
        "👋","🤚","🖐️","✋","🖖","👌","🤌","🤏","✌️","🤞","🤟","🤘","🤙","👈","👉","👆","🖕","👇","☝️","👍",
        "👎","✊","👊","🤛","🤜","👏","🙌","👐","🤲","🤝","🙏","✍️","💅","🤳","💪","🦾","🦵","🦿","🦶","👂",
        "🦻","👃","🧠","🫀","🫁","🦷","🦴","👀","👁️","👅","👄","👶","🧒","👦","👧","🧑","👱","👨","🧔","👩",
        "🧓","👴","👵","🙍","🙎","🙅","🙆","💁","🙋","🧏","🙇","🤦","🤷","👮","🕵️","💂","🥷","👷","🤴","👸",
    )),
    EmojiCategory("Nature", listOf(
        "🐶","🐱","🐭","🐹","🐰","🦊","🐻","🐼","🐨","🐯","🦁","🐮","🐷","🐸","🐵","🙈","🙉","🙊","🐒","🐔",
        "🐧","🐦","🐤","🐣","🐥","🦆","🦅","🦉","🦇","🐺","🐗","🐴","🦄","🐝","🐛","🦋","🐌","🐞","🐜","🪰",
        "🪲","🪳","🦟","🦗","🕷️","🕸️","🦂","🐢","🐍","🦎","🦖","🦕","🐙","🦑","🦐","🦞","🦀","🐡","🐠","🐟",
        "🐬","🐳","🐋","🦈","🐊","🐅","🐆","🦓","🦍","🦧","🐘","🦛","🦏","🐪","🐫","🦒","🦘","🦬","🐃","🐂",
        "🌵","🎄","🌲","🌳","🌴","🌱","🌿","☘️","🍀","🎍","🎋","🍃","🍂","🍁","🌾","🌷","🌹","🥀","🌺","🌸",
        "🌼","🌻","🌞","🌝","🌚","🌙","🌛","🌜","⭐","🌟","✨","⚡","🔥","🌈","☀️","🌤️","⛅","🌧️","⛈️","❄️",
    )),
    EmojiCategory("Food", listOf(
        "🍏","🍎","🍐","🍊","🍋","🍌","🍉","🍇","🍓","🫐","🍈","🍒","🍑","🥭","🍍","🥥","🥝","🍅","🍆","🥑",
        "🥦","🥬","🥒","🌶️","🌽","🥕","🧄","🧅","🥔","🍠","🥐","🥯","🍞","🥖","🥨","🧀","🥚","🍳","🧈","🥞",
        "🧇","🥓","🥩","🍗","🍖","🌭","🍔","🍟","🍕","🥪","🥙","🧆","🌮","🌯","🥗","🥘","🍝","🍜","🍲","🍛",
        "🍣","🍱","🥟","🦪","🍤","🍙","🍚","🍘","🍥","🥠","🥮","🍢","🍡","🍧","🍨","🍦","🥧","🧁","🍰","🎂",
        "🍮","🍭","🍬","🍫","🍿","🍩","🍪","☕","🍵","🧃","🥤","🧋","🍺","🍻","🥂","🍷","🥃","🍸","🍹","🍾",
    )),
    EmojiCategory("Travel", listOf(
        "🚗","🚕","🚙","🚌","🚎","🏎️","🚓","🚑","🚒","🚐","🛻","🚚","🚛","🚜","🏍️","🛵","🚲","🛴","🛹","🚨",
        "🚔","🚍","🚘","🚖","🚡","🚠","🚟","🚃","🚋","🚞","🚝","🚄","🚅","🚈","🚂","🚆","🚇","🚊","🚉","✈️",
        "🛫","🛬","🛩️","💺","🛰️","🚀","🛸","🚁","🛶","⛵","🚤","🛥️","🛳️","⛴️","🚢","⚓","🪝","⛽","🚧","🚦",
        "🚥","🗺️","🗿","🗽","🗼","🏰","🏯","🏟️","🎡","🎢","🎠","⛲","⛱️","🏖️","🏝️","🏜️","🌋","⛰️","🏔️","🗻",
        "🏕️","⛺","🏠","🏡","🏘️","🏚️","🏗️","🏭","🏢","🏬","🏣","🏤","🏥","🏦","🏨","🏪","🏫","🏩","💒","🏛️",
        "🌍","🌎","🌏","🌐","🗾","🧭","🏔️","🏙️","🌆","🌇","🌃","🌉","🌁","🏞️","🌅","🌄","🌠","🎇","🎆","🗿",
    )),
    EmojiCategory("Objects", listOf(
        "⌚","📱","💻","⌨️","🖥️","🖨️","🖱️","🖲️","💽","💾","💿","📀","📼","📷","📸","📹","🎥","📽️","🎞️","📞",
        "☎️","📟","📠","📺","📻","🎙️","🎚️","🎛️","🧭","⏱️","⏲️","⏰","🕰️","⌛","⏳","📡","🔋","🔌","💡","🔦",
        "🕯️","🪔","🧯","🛢️","💸","💵","💴","💶","💷","🪙","💰","💳","💎","⚖️","🪜","🧰","🪛","🔧","🔨","⚒️",
        "🛠️","⛏️","🪚","🔩","⚙️","🪤","🧱","⛓️","🧲","🔫","💣","🧨","🪓","🔪","🗡️","⚔️","🛡️","🚬","⚰️","🪦",
        "⚱️","🏺","🔮","📿","🧿","💈","⚗️","🔭","🔬","🕳️","🩹","🩺","💊","💉","🩸","🧬","🦠","🧫","🧪","🌡️",
        "🧹","🪠","🧺","🧻","🚽","🚰","🚿","🛁","🛀","🧼","🪥","🪒","🧽","🪣","🧴","🛎️","🔑","🗝️","🚪","🪑",
        "🛋️","🛏️","🛌","🧸","🪆","🖼️","🪞","🪟","🛍️","🛒","🎁","🎈","🎏","🎀","🪄","🪅","🎊","🎉","🪩","🎎",
        "📚","📖","📕","📗","📘","📙","📓","📒","📔","📝","✏️","✒️","🖋️","🖊️","🖌️","🖍️","📁","📂","📅","📆",
        "🗓️","📇","📈","📉","📊","📋","📌","📍","📎","🖇️","📏","📐","✂️","🗃️","🗄️","🗑️","🔒","🔓","🔏","🔐",
        "🔑","🔔","🔕","🎵","🎶","🎼","🎤","🎧","🎷","🎸","🎹","🎺","🎻","🪕","🥁","🪘","📢","📣","📯","🔊",
    )),
    EmojiCategory("Symbols", listOf(
        "❤️","🧡","💛","💚","💙","💜","🖤","🤍","🤎","💔","❣️","💕","💞","💓","💗","💖","💘","💝","💟","☮️",
        "✝️","☪️","🕉️","☸️","✡️","🔯","🕎","☯️","☦️","🛐","⛎","♈","♉","♊","♋","♌","♍","♎","♏","♐",
        "♑","♒","♓","🆔","⚛️","🉑","☢️","☣️","📴","📳","📵","📶","📈","📉","📊","♻️","⚜️","🔱","📛","🔰",
        "⭕","✅","☑️","✔️","❌","❎","➖","➗","✖️","➕","➰","➿","〽️","✳️","✴️","❇️","‼️","⁉️","❓","❔",
        "❕","❗","〰️","💤","🔔","🔕","🔈","🔇","🚫","🈲","🈳","🈴","🈵","🈹","🈺","🉐","©️","®️","™️","💯",
        "🔞","⚠️","🚸","🔝","🔙","🔛","🔜","🔚","⏳","⌛","⏰","⌚","🕐","🕑","🕒","🕓","🕔","🕕","🕖","🕗",
        "🕘","🕙","🕚","🕛","⭐","🌟","✨","💥","💫","💦","💨","💬","🗯️","💭","🕳️","🎵","🎶","🎼","🎤","🎧",
    )),
    EmojiCategory("Flags", listOf(
        "🏁","🚩","🎌","🏴","🏳️","🏳️‍🌈","🏳️‍⚧️","🏴‍☠️","🇮🇷","🇺🇸","🇬🇧","🇹🇷","🇦🇪","🇸🇦","🇩🇪","🇫🇷","🇮🇹","🇪🇸","🇨🇳","🇯🇵",
        "🇰🇷","🇮🇳","🇷🇺","🇺🇦","🇨🇦","🇧🇷","🇦🇺","🇳🇱","🇸🇪","🇨🇭","🇦🇹","🇵🇱","🇮🇶","🇦🇫","🇵🇰","🇦🇿","🇦🇲","🇬🇪","🇶🇦","🇰🇼",
    )),
)

@Composable
private fun EmojiPage(
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    editorAction: ImeEditorAction,
    onLetters: () -> Unit,
) {
    var category by rememberSaveable { mutableStateOf(0) }
    val current = EMOJI_CATEGORIES[category.coerceIn(0, EMOJI_CATEGORIES.lastIndex)]
    Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("ime_emoji_categories"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EMOJI_CATEGORIES.forEachIndexed { index, item ->
                val selected = index == category
                Box(
                    Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (selected) kb.accent.copy(alpha = 0.16f) else kb.key)
                        .clickable(role = Role.Tab) { category = index }
                        .testTag("ime_emoji_tab_$index"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) kb.accent else kb.subtleText,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier.fillMaxWidth().height(204.dp).testTag("ime_emoji_grid"),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(current.emojis.distinct()) { emoji ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(kb.key)
                        .clickable(role = Role.Button) { actions.onKey(emoji) }
                        .testTag("ime_emoji_$emoji")
                        .semantics { contentDescription = emoji; role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 22.sp, maxLines = 1)
                }
            }
        }
        KeyRow {
            ImeKey(
                label = strings.letters(),
                modifier = Modifier.weight(1.6f),
                contentDescription = strings.letters(),
                kb = kb,
                special = true,
                onClick = onLetters,
                tag = "ime_letters_key",
            )
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.5f),
                kb = kb,
                onClick = actions.onBackspace,
                onDeleteWord = actions.onDeleteWord,
                tag = "ime_backspace_key",
            )
            ImeSpaceBar(
                modifier = Modifier.weight(3.6f),
                label = " ",
                contentDescription = strings.space(),
                kb = kb,
                actions = actions,
                tag = "ime_space_key",
            )
            ImeIconKey(
                icon = editorEnterIcon(editorAction, kb.onAccent),
                contentDescription = editorEnterDescription(editorAction, strings),
                modifier = Modifier.weight(1.5f),
                kb = kb,
                primary = true,
                onClick = actions.onEnter,
                tag = "ime_enter_key",
            )
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ImeSpaceBar(
    modifier: Modifier = Modifier,
    label: String,
    contentDescription: String,
    kb: GboardKeyboardPalette,
    actions: ImePanelActions,
    tag: String,
    textSize: Float = 21f,
    subtle: Boolean = false,
    corner: Dp = 12.dp,
) {
    val view = LocalView.current
    val currentOnSpace by androidx.compose.runtime.rememberUpdatedState(actions.onSpace)
    val currentOnMoveCursor by androidx.compose.runtime.rememberUpdatedState(actions.onMoveCursor)
    Box(
        modifier
            .height(53.dp)
            .clip(RoundedCornerShape(corner))
            .background(kb.key)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalX = 0f
                    var steps = 0
                    var moved = false
                    val stepPx = 20.dp.toPx()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            if (!moved) {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                currentOnSpace()
                            }
                            break
                        }
                        totalX += change.positionChange().x
                        val target = (totalX / stepPx).toInt()
                        while (steps < target) { currentOnMoveCursor(1); steps++ }
                        while (steps > target) { currentOnMoveCursor(-1); steps-- }
                        if (abs(totalX) > 12.dp.toPx()) moved = true
                        change.consume()
                    }
                }
            }
            .testTag(tag)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
                onClick { currentOnSpace(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = textSize.sp),
            color = if (subtle) kb.subtleText else kb.keyText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImeKey(
    label: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    kb: GboardKeyboardPalette,
    special: Boolean = false,
    subtle: Boolean = false,
    textSize: Float = 21f,
    height: Dp = 53.dp,
    corner: Dp = 12.dp,
    alternates: List<String> = emptyList(),
    onAlternate: (String) -> Unit = {},
    showPreview: Boolean = true,
    onClick: () -> Unit,
    tag: String? = null,
) {
    val bg = if (special) kb.specialKey else kb.key
    val fg = when {
        special -> kb.specialKeyText
        subtle -> kb.subtleText
        else -> kb.keyText
    }
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var showAlternates by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .height(height)
            .shadow(1.dp, shape, clip = false)
            .clip(shape)
            .background(bg)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                },
                onLongClick = {
                    if (alternates.isNotEmpty()) {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showAlternates = true
                    }
                },
            )
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription; role = Role.Button } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = textSize.sp),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // Gboard-style key press preview bubble.
        if (pressed && showPreview && label.isNotBlank() && !showAlternates) {
            val scale by animateFloatAsState(if (pressed) 1f else 0.6f, tween(90), label = "keyPreviewScale")
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, -66),
                onDismissRequest = { },
                properties = PopupProperties(focusable = false),
            ) {
                Box(
                    Modifier
                        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = scale }
                        .shadow(4.dp, RoundedCornerShape(14.dp), clip = false)
                        .clip(RoundedCornerShape(14.dp))
                        .background(kb.key)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("ime_key_preview"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = (textSize + 7f).sp),
                        color = fg,
                        maxLines = 1,
                    )
                }
            }
        }
        if (showAlternates && alternates.isNotEmpty()) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, -56),
                onDismissRequest = { showAlternates = false },
                properties = PopupProperties(focusable = false),
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(kb.specialKey)
                        .padding(4.dp)
                        .testTag("ime_alternates_popup"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (alt in alternates) {
                        Box(
                            Modifier
                                .size(width = 40.dp, height = 44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(kb.key)
                                .clickable(role = Role.Button) {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    showAlternates = false
                                    onAlternate(alt)
                                }
                                .testTag("ime_alt_$alt"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                alt,
                                style = MaterialTheme.typography.titleMedium,
                                color = kb.keyText,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImeIconKey(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    kb: GboardKeyboardPalette,
    primary: Boolean = false,
    special: Boolean = false,
    tint: Color = kb.keyText,
    height: Dp = 53.dp,
    corner: Dp = 12.dp,
    showDot: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    tag: String? = null,
) {
    val bg = when {
        primary -> kb.accent
        special -> kb.specialKey
        else -> kb.key
    }
    val fg = when {
        primary -> kb.onAccent
        special -> kb.specialKeyText
        else -> tint
    }
    val view = LocalView.current
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .height(height)
            .shadow(if (primary) 1.dp else 0.dp, shape, clip = false)
            .clip(shape)
            .background(bg)
            .combinedClickable(
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                },
                onLongClick = onLongClick?.let { {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    it()
                } },
            )
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .semantics { this.contentDescription = contentDescription; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, fg, Modifier.size(24.dp))
        if (showDot) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
        }
    }
}

/** Backspace with Gboard-style tap and hold-to-delete repeat (cancels dictation via controller). */
@Composable
private fun ImeRepeatIconKey(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    kb: GboardKeyboardPalette,
    onClick: () -> Unit,
    tag: String,
    height: Dp = 50.dp,
    onDeleteWord: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val currentOnClick by androidx.compose.runtime.rememberUpdatedState(onClick)
    val currentOnDeleteWord by androidx.compose.runtime.rememberUpdatedState(onDeleteWord)
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        delay(450)
        while (pressed) {
            currentOnClick()
            delay(65)
        }
    }
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) kb.key else kb.specialKey)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    currentOnClick()
                    pressed = true
                    var totalX = 0f
                    var swiped = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        totalX += change.positionChange().x
                        val delete = currentOnDeleteWord
                        if (delete != null && totalX < -36.dp.toPx() && !swiped) {
                            swiped = true
                            pressed = false
                            change.consume()
                            delete()
                            break
                        }
                        change.consume()
                    }
                    pressed = false
                }
            }
            .testTag(tag)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
                onClick { currentOnClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, kb.specialKeyText, Modifier.size(25.dp))
    }
}
