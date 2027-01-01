package com.tinyasr.sample.ime

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.TranslateLanguageInfo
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
)

private enum class ImePage { Letters, Numbers, Symbols }
private enum class TypingLayout { English, Persian }
private enum class ShiftState { Off, Single, Caps }
private enum class ImeOverlay { None, VoiceLanguages, TranslateTargets, Options }

/**
 * Gboard-style Compose keyboard: large ergonomic keys, optional top number row, English QWERTY +
 * Persian layouts, numbers/symbols pages, shift/caps, hold-to-delete backspace, prominent mic key,
 * voice-language picker for all 94 catalog languages, optional speech translation (TinyTranslate)
 * with target picker, and a compact toolbar. No brand text and no transcript preview — dictated
 * and translated text goes only into the focused input field via InputConnection.
 */
@Composable
fun VoiceImePanel(
    state: VoiceImeState,
    languages: List<LanguageInfo>,
    strings: ImeStrings,
    actions: ImePanelActions,
    translateLanguages: List<TranslateLanguageInfo> = emptyList(),
) {
    val kb = gboardKeyboardPalette()
    val cs = MaterialTheme.colorScheme
    var page by rememberSaveable { mutableStateOf(ImePage.Letters) }
    var layout by rememberSaveable { mutableStateOf(if (state.language == Language.PERSIAN) TypingLayout.Persian else TypingLayout.English) }
    var shiftMode by rememberSaveable { mutableStateOf(ShiftState.Off) }
    var overlay by rememberSaveable { mutableStateOf(ImeOverlay.None) }
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.language, state.detectedLanguage) {
        when (val lang = if (state.language == Language.AUTO) state.detectedLanguage else state.language) {
            Language.PERSIAN -> layout = TypingLayout.Persian
            Language.ENGLISH -> layout = TypingLayout.English
            null -> Unit
            else -> Unit
        }
        shiftMode = ShiftState.Off
    }
    LaunchedEffect(state.listening, state.preparing, state.translating) {
        if (state.listening || state.preparing || state.translating) overlay = ImeOverlay.None
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(kb.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 2.dp, bottom = 6.dp)
            .testTag("ime_panel"),
    ) {
        val autoDetected = if (state.language == Language.AUTO && state.detectedLanguage != null) {
            languages.firstOrNull { it.code.equals(state.detectedLanguage.code, ignoreCase = true) }?.nativeName
                ?: state.detectedLanguage.code.uppercase()
        } else null
        val voiceLanguageLabel = if (autoDetected != null) strings.languageLabel(Language.AUTO) + " · " + autoDetected else strings.languageLabel(state.language)
        KeyboardToolbar(
            state = state,
            strings = strings,
            actions = actions,
            translateLanguages = translateLanguages,
            kb = kb,
            errorColor = cs.error,
            voiceLanguageLabel = voiceLanguageLabel,
            voiceLanguageShortLabel = if (state.language == Language.AUTO) strings.languageLabel(Language.AUTO) else voiceLanguageLabel,
            onOverlay = { next ->
                overlay = if (overlay == next) ImeOverlay.None else next
                query = ""
            },
        )
        Spacer(Modifier.height(4.dp))
        when (overlay) {
            ImeOverlay.VoiceLanguages -> VoiceLanguagePicker(
                languages = languages,
                selected = state.language,
                query = query,
                onQuery = { query = it },
                strings = strings,
                kb = kb,
                onSelect = { lang -> actions.onSelectLanguage(lang); overlay = ImeOverlay.None; query = "" },
            )
            ImeOverlay.TranslateTargets -> TranslateTargetPicker(
                languages = translateLanguages,
                selected = state.translateTarget,
                resolvedTarget = state.resolvedTarget,
                query = query,
                onQuery = { query = it },
                strings = strings,
                kb = kb,
                onSelect = { code -> actions.onSelectTranslateTarget(code); overlay = ImeOverlay.None; query = "" },
            )
            ImeOverlay.Options -> KeyboardOptionsPanel(
                state = state,
                strings = strings,
                actions = actions,
                kb = kb,
                onOpenLanguages = { overlay = ImeOverlay.VoiceLanguages; query = "" },
                onOpenTranslateTargets = { overlay = ImeOverlay.TranslateTargets; query = "" },
            )
            ImeOverlay.None -> {
                val spaceLabel = if (layout == TypingLayout.Persian) strings.layoutPersian() else strings.layoutEnglish()
                when (page) {
                    ImePage.Letters -> {
                        if (state.numberRow) {
                            NumberRow(kb = kb, actions = actions, persian = layout == TypingLayout.Persian)
                            Spacer(Modifier.height(6.dp))
                        }
                        if (layout == TypingLayout.English) {
                            EnglishLayout(
                                shiftMode = shiftMode,
                                strings = strings,
                                actions = actions,
                                kb = kb,
                                spaceLabel = spaceLabel,
                                micBusy = state.listening || state.translating,
                                onShift = {
                                    shiftMode = when (shiftMode) {
                                        ShiftState.Off -> ShiftState.Single
                                        ShiftState.Single -> ShiftState.Caps
                                        ShiftState.Caps -> ShiftState.Off
                                    }
                                },
                                onLetter = { ch ->
                                    actions.onKey(if (shiftMode != ShiftState.Off) ch.uppercaseChar().toString() else ch.toString())
                                    if (shiftMode == ShiftState.Single) shiftMode = ShiftState.Off
                                },
                                onLayoutToggle = { layout = TypingLayout.Persian; shiftMode = ShiftState.Off },
                                onPage = { page = it },
                            )
                        } else {
                            PersianLayout(
                                strings = strings,
                                actions = actions,
                                kb = kb,
                                spaceLabel = spaceLabel,
                                micBusy = state.listening || state.translating,
                                onLayoutToggle = { layout = TypingLayout.English },
                                onPage = { page = it },
                            )
                        }
                    }
                    ImePage.Numbers -> SymbolPage(
                        rows = listOf(
                            "1234567890".map { it.toString() },
                            "@#\$_&-+()/".map { it.toString() },
                            listOf("*", "\"", "'", ":", ";", "!", "?"),
                        ),
                        leftKey = "#+=",
                        onLeftKey = { page = ImePage.Symbols },
                        leftDesc = strings.symbols(),
                        onLetters = { page = ImePage.Letters },
                        strings = strings,
                        actions = actions,
                        kb = kb,
                        micBusy = state.listening || state.translating,
                    )
                    ImePage.Symbols -> SymbolPage(
                        rows = listOf(
                            listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "="),
                            listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•"),
                            listOf("`", "\"", "'", ":", ";", "!", "?"),
                        ),
                        leftKey = "123",
                        onLeftKey = { page = ImePage.Numbers },
                        leftDesc = strings.numbersKey(),
                        onLetters = { page = ImePage.Letters },
                        strings = strings,
                        actions = actions,
                        kb = kb,
                        micBusy = state.listening || state.translating,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyboardToolbar(
    state: VoiceImeState,
    strings: ImeStrings,
    actions: ImePanelActions,
    translateLanguages: List<TranslateLanguageInfo>,
    kb: GboardKeyboardPalette,
    errorColor: Color,
    voiceLanguageLabel: String,
    voiceLanguageShortLabel: String,
    onOverlay: (ImeOverlay) -> Unit,
) {
    val statusColor = when {
        state.statusIsError -> errorColor
        state.translating || state.listening -> kb.accent
        else -> kb.subtleText
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).background(kb.toolbar)) {
        val compact = maxWidth < 460.dp
        Row(
            Modifier.fillMaxSize().padding(horizontal = if (compact) 2.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.status.isNotEmpty() && (state.status != strings.statusIdle() || state.statusIsError || state.permissionNeeded)) {
                Text(
                    state.status,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = if (compact) 3.dp else 6.dp).testTag("ime_status"),
                )
            } else {
                Spacer(Modifier.weight(1f))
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
                    compact = compact,
                )
                ToolbarIconButton(
                    icon = AppIcons.close(kb.keyText),
                    contentDescription = strings.clear(),
                    tag = "ime_clear_button",
                    onClick = actions.onClear,
                    tint = kb.keyText,
                    compact = compact,
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { onOverlay(ImeOverlay.VoiceLanguages) }
                    .testTag("ime_language_button")
                    .semantics {
                        contentDescription = strings.languageButtonLabel()
                        role = Role.Button
                        stateDescription = strings.languageLabel(state.language)
                    }
                    .padding(horizontal = if (compact) 5.dp else 8.dp, vertical = if (compact) 7.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(AppIcons.globe(kb.keyText), kb.keyText, Modifier.size(if (compact) 18.dp else 20.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    if (compact) voiceLanguageShortLabel else voiceLanguageLabel,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    color = kb.keyText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = if (compact) 46.dp else 108.dp),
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
                    compact = compact,
                )
                if (state.translateEnabled) {
                    val targetCode = state.resolvedTarget?.code
                    val targetInfo = translateLanguages.firstOrNull { it.code == targetCode }
                    val label = if (compact) (targetCode?.uppercase() ?: strings.languageLabel(Language.AUTO))
                        else targetInfo?.nativeName ?: targetCode?.uppercase() ?: strings.languageLabel(Language.AUTO)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(kb.accent.copy(alpha = 0.14f))
                            .clickable(role = Role.Button) { onOverlay(ImeOverlay.TranslateTargets) }
                            .testTag("ime_translate_target_button")
                            .semantics {
                                contentDescription = strings.translateTargetButtonLabel()
                                role = Role.Button
                            }
                            .padding(horizontal = if (compact) 5.dp else 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                            color = kb.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = if (compact) 36.dp else 58.dp),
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
                compact = compact,
            )
            ToolbarIconButton(
                icon = AppIcons.chevronDown(kb.keyText),
                contentDescription = strings.hide(),
                tag = "ime_hide_button",
                onClick = actions.onHide,
                tint = kb.keyText,
                compact = compact,
            )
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
        AppIcon(icon, tint, Modifier.size(if (compact) 20.dp else 22.dp))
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
    val latin = "1234567890"
    val persianDigits = "۱۲۳۴۵۶۷۸۹۰"
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((i, digit) in latin.withIndex()) {
            val shown = if (persian) persianDigits[i].toString() else digit.toString()
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(kb.key)
                    .clickable(role = Role.Button) { actions.onKey(shown) }
                    .testTag("ime_number_$digit")
                    .semantics { contentDescription = shown; role = Role.Button },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    shown,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 19.sp),
                    color = kb.keyText,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun VoiceLanguagePicker(
    languages: List<LanguageInfo>,
    selected: Language,
    query: String,
    onQuery: (String) -> Unit,
    strings: ImeStrings,
    kb: GboardKeyboardPalette,
    onSelect: (Language) -> Unit,
) {
    val filtered = remember(query, languages) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            val pinned = listOfNotNull(languages.firstOrNull { it.code == "en" }, languages.firstOrNull { it.code == "fa" })
            val pinnedCodes = pinned.map { it.code }.toSet()
            pinned + languages.filter { it.code !in pinnedCodes }
        } else {
            languages.filter {
                it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                    it.code.lowercase().contains(q) || it.bcp47.lowercase().contains(q)
            }
        }
    }
    PickerScaffold(
        title = strings.languageTitle(),
        query = query,
        onQuery = onQuery,
        placeholder = strings.searchLanguages(),
        tag = "ime_language_picker",
        kb = kb,
    ) {
        item(key = "auto") {
            PickerRow(
                title = strings.automaticTitle(),
                subtitle = strings.languageLabel(Language.AUTO),
                selected = selected == Language.AUTO,
                onClick = { onSelect(Language.AUTO) },
                tag = "ime_language_auto",
                kb = kb,
            )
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
    query: String,
    onQuery: (String) -> Unit,
    strings: ImeStrings,
    kb: GboardKeyboardPalette,
    onSelect: (String?) -> Unit,
) {
    val filtered = remember(query, languages) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            val pinned = listOfNotNull(languages.firstOrNull { it.code == "en" }, languages.firstOrNull { it.code == "fa" })
            val pinnedCodes = pinned.map { it.code }.toSet()
            pinned + languages.filter { it.code !in pinnedCodes }
        } else {
            languages.filter {
                it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                    it.code.lowercase().contains(q) || it.aliases.any { a -> a.lowercase().contains(q) }
            }
        }
    }
    PickerScaffold(
        title = strings.translateTargetTitle(),
        query = query,
        onQuery = onQuery,
        placeholder = strings.searchLanguages(),
        tag = "ime_translate_target_picker",
        kb = kb,
    ) {
        item(key = "auto") {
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
    onQuery: (String) -> Unit,
    placeholder: String,
    tag: String,
    kb: GboardKeyboardPalette,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .height(302.dp)
            .background(kb.background)
            .padding(horizontal = 8.dp)
            .testTag(tag),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = kb.keyText,
                modifier = Modifier.weight(1f),
            )
            Row(
                Modifier
                    .weight(1.25f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(kb.key)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(AppIcons.search(kb.subtleText), kb.subtleText, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = kb.keyText),
                    cursorBrush = SolidColor(kb.accent),
                    modifier = Modifier.fillMaxWidth().testTag(if (tag == "ime_language_picker") "ime_language_search" else "ime_translate_target_search"),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = kb.subtleText, maxLines = 1)
                            inner()
                        }
                    },
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), content = content)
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
            .height(52.dp)
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) kb.accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .semantics { role = Role.Button }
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
            )
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = kb.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    onOpenLanguages: () -> Unit,
    onOpenTranslateTargets: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .height(302.dp)
            .background(kb.background)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("ime_options_panel"),
    ) {
        Text(
            strings.keyboardOptionsTitle(),
            style = MaterialTheme.typography.titleMedium,
            color = kb.keyText,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(kb.key)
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
                        value = state.resolvedTarget?.code?.uppercase() ?: strings.translateAutoTarget(),
                        tag = "ime_options_translate_target",
                        kb = kb,
                        onClick = onOpenTranslateTargets,
                    )
                }
            }
            OptionLinkRow(
                title = strings.languageButtonLabel(),
                value = strings.languageLabel(state.language),
                tag = "ime_options_language",
                kb = kb,
                onClick = onOpenLanguages,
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
            .height(52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .testTag(tag)
            .semantics { role = Role.Switch; stateDescription = if (checked) "on" else "off" }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = kb.keyText, modifier = Modifier.weight(1f))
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
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = kb.keyText, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelLarge, color = kb.accent, maxLines = 1)
        Spacer(Modifier.width(4.dp))
        AppIcon(AppIcons.chevronDown(kb.subtleText), kb.subtleText, Modifier.size(18.dp))
    }
}

@Composable
private fun EnglishLayout(
    shiftMode: ShiftState,
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    spaceLabel: String,
    micBusy: Boolean,
    onShift: () -> Unit,
    onLetter: (Char) -> Unit,
    onLayoutToggle: () -> Unit,
    onPage: (ImePage) -> Unit,
) {
    val shifted = shiftMode != ShiftState.Off
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LetterKeys("qwertyuiop", shifted, kb, onLetter)
        LetterKeys("asdfghjkl", shifted, kb, onLetter)
        KeyRow {
            ImeIconKey(
                icon = AppIcons.shift(if (shifted) kb.accent else kb.keyText),
                contentDescription = if (shiftMode == ShiftState.Caps) strings.capsLock() else strings.shift(),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                special = true,
                tint = if (shifted) kb.accent else kb.keyText,
                onClick = onShift,
                tag = "ime_shift_key",
            )
            for (ch in "zxcvbnm") {
                ImeKey(
                    label = if (shifted) ch.uppercaseChar().toString() else ch.toString(),
                    modifier = Modifier.weight(1f),
                    kb = kb,
                    onClick = { onLetter(ch) },
                )
            }
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                onClick = actions.onBackspace,
                tag = "ime_backspace_key",
            )
        }
        // update shift state after letter in caller? EnglishLayout gets onLetter for row3 only; see wrapper below.
        BottomRow(
            strings = strings,
            actions = actions,
            kb = kb,
            layoutLabel = "فا",
            onLayoutToggle = onLayoutToggle,
            page = onPage,
            micBusy = micBusy,
            commaLabel = ",",
            periodLabel = ".",
            spaceLabel = spaceLabel,
        )
    }
}

@Composable
private fun LetterKeys(row: String, shifted: Boolean, kb: GboardKeyboardPalette, onLetter: (Char) -> Unit) {
    KeyRow {
        for (ch in row) {
            val label = if (shifted) ch.uppercaseChar().toString() else ch.toString()
            ImeKey(label = label, modifier = Modifier.weight(1f), kb = kb, onClick = { onLetter(ch) })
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
    onLayoutToggle: () -> Unit,
    onPage: (ImePage) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in listOf("ضصثقفغعهخحجچ", "شسیبلاتنمکگ")) {
            KeyRow {
                for (ch in row) ImeKey(label = ch.toString(), modifier = Modifier.weight(1f), kb = kb, onClick = { actions.onKey(ch.toString()) })
            }
        }
        KeyRow {
            for (ch in "ظطزرذدپوژ") {
                ImeKey(label = ch.toString(), modifier = Modifier.weight(1f), kb = kb, onClick = { actions.onKey(ch.toString()) })
            }
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.45f),
                kb = kb,
                onClick = actions.onBackspace,
                tag = "ime_backspace_key",
            )
        }
        BottomRow(
            strings = strings,
            actions = actions,
            kb = kb,
            layoutLabel = "EN",
            onLayoutToggle = onLayoutToggle,
            page = onPage,
            micBusy = micBusy,
            commaLabel = "،",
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
    strings: ImeStrings,
    actions: ImePanelActions,
    kb: GboardKeyboardPalette,
    micBusy: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in rows.dropLast(1)) {
            KeyRow {
                for (label in row) ImeKey(label = label, modifier = Modifier.weight(1f), kb = kb, onClick = { actions.onKey(label) })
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
            for (label in rows.last()) ImeKey(label = label, modifier = Modifier.weight(1f), kb = kb, onClick = { actions.onKey(label) })
            ImeRepeatIconKey(
                icon = AppIcons.backspace(kb.keyText),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.35f),
                kb = kb,
                onClick = actions.onBackspace,
                tag = "ime_backspace_key",
            )
        }
        KeyRow {
            ImeKey(
                label = "ABC",
                modifier = Modifier.weight(1.45f),
                contentDescription = strings.letters(),
                kb = kb,
                special = true,
                onClick = onLetters,
                tag = "ime_letters_key",
            )
            ImeIconKey(
                icon = if (micBusy) AppIcons.stop(kb.onAccent) else AppIcons.mic(kb.onAccent),
                contentDescription = if (micBusy) strings.micStop() else strings.micStart(),
                modifier = Modifier.weight(1.15f),
                kb = kb,
                primary = true,
                onClick = actions.onMic,
                tag = "ime_mic_button",
            )
            ImeKey(label = " ", modifier = Modifier.weight(3.4f), contentDescription = strings.space(), kb = kb, onClick = actions.onSpace, tag = "ime_space_key")
            ImeIconKey(
                icon = AppIcons.enter(kb.onAccent),
                contentDescription = strings.enter(),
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
    layoutLabel: String,
    onLayoutToggle: () -> Unit,
    page: (ImePage) -> Unit,
    micBusy: Boolean,
    commaLabel: String,
    periodLabel: String,
    spaceLabel: String,
) {
    KeyRow {
        ImeKey(
            label = layoutLabel,
            modifier = Modifier.weight(1.25f),
            contentDescription = strings.switchLayout(),
            kb = kb,
            special = true,
            onClick = onLayoutToggle,
            tag = "ime_layout_key",
        )
        ImeKey(
            label = "?123",
            modifier = Modifier.weight(1.35f),
            contentDescription = strings.numbersKey(),
            kb = kb,
            special = true,
            onClick = { page(ImePage.Numbers) },
            tag = "ime_page_toggle",
        )
        ImeIconKey(
            icon = if (micBusy) AppIcons.stop(kb.onAccent) else AppIcons.mic(kb.onAccent),
            contentDescription = if (micBusy) strings.micStop() else strings.micStart(),
            modifier = Modifier.weight(1.15f),
            kb = kb,
            primary = true,
            onClick = actions.onMic,
            tag = "ime_mic_button",
        )
        ImeKey(label = commaLabel, modifier = Modifier.weight(0.85f), kb = kb, onClick = { actions.onKey(commaLabel) })
        ImeKey(
            label = spaceLabel,
            modifier = Modifier.weight(3.4f),
            contentDescription = strings.space(),
            kb = kb,
            textSize = 14f,
            subtle = true,
            onClick = actions.onSpace,
            tag = "ime_space_key",
        )
        ImeKey(label = periodLabel, modifier = Modifier.weight(0.85f), kb = kb, onClick = { actions.onKey(periodLabel) })
        ImeIconKey(
            icon = AppIcons.enter(kb.onAccent),
            contentDescription = strings.enter(),
            modifier = Modifier.weight(1.45f),
            kb = kb,
            primary = true,
            onClick = actions.onEnter,
            tag = "ime_enter_key",
        )
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ImeKey(
    label: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    kb: GboardKeyboardPalette,
    special: Boolean = false,
    subtle: Boolean = false,
    textSize: Float = 21f,
    onClick: () -> Unit,
    tag: String? = null,
) {
    val bg = if (special) kb.specialKey else kb.key
    val fg = when {
        special -> kb.specialKeyText
        subtle -> kb.subtleText
        else -> kb.keyText
    }
    Box(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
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
    }
}

@Composable
private fun ImeIconKey(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    kb: GboardKeyboardPalette,
    primary: Boolean = false,
    special: Boolean = false,
    tint: Color = kb.keyText,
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
    Box(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .semantics { this.contentDescription = contentDescription; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, fg, Modifier.size(25.dp))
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
) {
    val currentOnClick by androidx.compose.runtime.rememberUpdatedState(onClick)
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
            .height(50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(kb.specialKey)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    currentOnClick()
                    pressed = true
                    waitForUpOrCancellation()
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
