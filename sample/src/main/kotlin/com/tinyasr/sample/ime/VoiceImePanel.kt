package com.tinyasr.sample.ime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.ui.AppIcon
import com.tinyasr.sample.ui.AppIcons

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
)

private enum class ImePage { Letters, Numbers, Symbols }
private enum class TypingLayout { English, Persian }

/**
 * Neo-minimal Gboard-style keyboard panel: full letter/symbol/number layouts for English and
 * Persian, shift/backspace/space/enter, voice mic key, voice-language picker for all catalog
 * languages, Copy/Clear/status strip (no brand, no duplicated transcript preview — dictated text
 * goes only into the focused input field via InputConnection).
 */
@Composable
fun VoiceImePanel(
    state: VoiceImeState,
    languages: List<LanguageInfo>,
    strings: ImeStrings,
    actions: ImePanelActions,
) {
    val cs = MaterialTheme.colorScheme
    var page by rememberSaveable { mutableStateOf(ImePage.Letters) }
    var layout by rememberSaveable { mutableStateOf(if (state.language == Language.PERSIAN) TypingLayout.Persian else TypingLayout.English) }
    var shift by rememberSaveable { mutableStateOf(false) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.language) {
        when (state.language) {
            Language.PERSIAN -> layout = TypingLayout.Persian
            Language.ENGLISH -> layout = TypingLayout.English
            else -> Unit
        }
    }
    LaunchedEffect(state.listening) {
        if (state.listening) { pickerOpen = false }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(cs.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 6.dp, bottom = 6.dp)
            .testTag("ime_panel"),
    ) {
        // Compact top strip: status + voice language selector + Copy/Clear (+ Open app if permission needed)
        Row(
            Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                state.status,
                style = MaterialTheme.typography.labelSmall,
                color = if (state.status.startsWith("error") || state.permissionNeeded) cs.error else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag("ime_status"),
            )
            if (state.permissionNeeded) {
                ImeTextAction(
                    text = strings.openApp(),
                    onClick = actions.onOpenApp,
                    color = cs.primary,
                    tag = "ime_open_app_button",
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            if (state.transcript.isNotBlank()) {
                ImeTextAction(
                    text = if (state.copied) strings.copied() else strings.copy(),
                    onClick = actions.onCopy,
                    color = if (state.copied) cs.primary else cs.onSurface,
                    tag = "ime_copy_button",
                )
                ImeTextAction(
                    text = strings.clear(),
                    onClick = actions.onClear,
                    color = cs.onSurfaceVariant,
                    tag = "ime_clear_button",
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = { pickerOpen = !pickerOpen; query = "" },
                    )
                    .testTag("ime_language_button")
                    .semantics { contentDescription = strings.languageButtonLabel() }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(AppIcons.globe(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    strings.languageLabel(state.language),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                )
            }
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = actions.onHide,
                    )
                    .testTag("ime_hide_button")
                    .semantics { contentDescription = strings.hide() },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcons.chevronDown(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        if (pickerOpen) {
            LanguagePicker(
                languages = languages,
                selected = state.language,
                query = query,
                onQuery = { query = it },
                strings = strings,
                onSelect = { lang -> actions.onSelectLanguage(lang); pickerOpen = false; query = "" },
            )
        } else {
            when (page) {
                ImePage.Letters -> {
                    if (layout == TypingLayout.English) {
                        LetterRows(
                            rows = listOf("qwertyuiop".toList(), "asdfghjkl".toList(), "zxcvbnm".toList()),
                            shift = shift,
                            strings = strings,
                            actions = actions,
                            onShift = { shift = !shift },
                            onLetter = { ch ->
                                actions.onKey(if (shift) ch.uppercaseChar().toString() else ch.toString())
                                if (shift) shift = false
                            },
                            onLayoutToggle = { layout = TypingLayout.Persian; shift = false },
                            layoutLabel = "فا",
                            page = page,
                            onPage = { page = it },
                            micListening = state.listening,
                        )
                    } else {
                        PersianRows(
                            rows = listOf(
                                "ضصثقفغعهخحجچ".toList(),
                                "شسیبلاتنمکگ".toList(),
                                "ظطزرذدپو".toList(),
                            ),
                            strings = strings,
                            actions = actions,
                            onLayoutToggle = { layout = TypingLayout.English },
                            layoutLabel = "EN",
                            page = page,
                            onPage = { page = it },
                            micListening = state.listening,
                        )
                    }
                }
                ImePage.Numbers -> SymbolPage(
                    rows = listOf(
                        "1234567890".map { it.toString() },
                        "-/:;()$&@\"".map { it.toString() },
                        listOf(".", ",", "?", "!", "'"),
                    ),
                    leftKey = "#+=",
                    onLeftKey = { page = ImePage.Symbols },
                    leftDesc = strings.symbols(),
                    onLetters = { page = ImePage.Letters },
                    strings = strings,
                    actions = actions,
                    micListening = state.listening,
                )
                ImePage.Symbols -> SymbolPage(
                    rows = listOf(
                        "[]{}#%^*+=".map { it.toString() },
                        "_\\|~<>€£¥•".map { it.toString() },
                        listOf(".", ",", "?", "!", "'"),
                    ),
                    leftKey = "123",
                    onLeftKey = { page = ImePage.Numbers },
                    leftDesc = strings.numbersKey(),
                    onLetters = { page = ImePage.Letters },
                    strings = strings,
                    actions = actions,
                    micListening = state.listening,
                )
            }
        }
    }
}

@Composable
private fun ImeTextAction(
    text: String,
    onClick: () -> Unit,
    color: Color,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .testTag(tag)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun LanguagePicker(
    languages: List<LanguageInfo>,
    selected: Language,
    query: String,
    onQuery: (String) -> Unit,
    strings: ImeStrings,
    onSelect: (Language) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val filtered = remember(query, languages) {
        val q = query.trim().lowercase()
        val pinned = listOfNotNull(languages.firstOrNull { it.code == "en" }, languages.firstOrNull { it.code == "fa" })
        val pinnedCodes = pinned.map { it.code }.toSet()
        val pool = if (q.isEmpty()) pinned + languages.filter { it.code !in pinnedCodes } else languages.filter {
            it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                it.code.lowercase().contains(q) || it.bcp47.lowercase().contains(q)
        }
        pool
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("ime_language_picker")) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(strings.languageTitle(), style = MaterialTheme.typography.labelMedium, color = cs.onSurface, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .weight(1.2f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cs.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier.fillMaxWidth().testTag("ime_language_search"),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) Text(strings.searchLanguages(), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            inner()
                        }
                    },
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 250.dp)) {
            item(key = "auto") {
                LanguageRow(
                    title = strings.automaticTitle(),
                    subtitle = strings.languageLabel(Language.AUTO),
                    selected = selected == Language.AUTO,
                    onClick = { onSelect(Language.AUTO) },
                    tag = "ime_language_auto",
                )
            }
            items(filtered, key = { it.code }) { info ->
                LanguageRow(
                    title = info.nativeName,
                    subtitle = info.displayName + " · " + info.bcp47,
                    selected = selected.code.equals(info.code, ignoreCase = true) && selected != Language.AUTO,
                    onClick = { onSelect(Language.of(info.code)) },
                    tag = "ime_language_${info.code}",
                    rtl = Transcript.isRtl(info.nativeName),
                )
            }
        }
    }
}

@Composable
private fun LanguageRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, tag: String, rtl: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) cs.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .testTag(tag)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) AppIcon(AppIcons.check(cs.primary), cs.primary, Modifier.size(15.dp))
    }
}

@Composable
private fun LetterRows(
    rows: List<List<Char>>,
    shift: Boolean,
    strings: ImeStrings,
    actions: ImePanelActions,
    onShift: () -> Unit,
    onLetter: (Char) -> Unit,
    onLayoutToggle: () -> Unit,
    layoutLabel: String,
    page: ImePage,
    onPage: (ImePage) -> Unit,
    micListening: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (row in rows.dropLast(1)) {
            KeyRow {
                for (ch in row) {
                    ImeKey(
                        label = if (shift) ch.uppercaseChar().toString() else ch.toString(),
                        modifier = Modifier.weight(1f),
                        onClick = { onLetter(ch) },
                    )
                }
            }
        }
        val lastRow = rows.last()
        KeyRow {
            ImeIconKey(
                icon = AppIcons.shift(if (shift) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface),
                contentDescription = strings.shift(),
                modifier = Modifier.weight(1.35f),
                primary = shift,
                onClick = onShift,
                tag = "ime_shift_key",
            )
            for (ch in lastRow) {
                ImeKey(
                    label = if (shift) ch.uppercaseChar().toString() else ch.toString(),
                    modifier = Modifier.weight(1f),
                    onClick = { onLetter(ch) },
                )
            }
            ImeIconKey(
                icon = AppIcons.backspace(MaterialTheme.colorScheme.onSurface),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.35f),
                onClick = actions.onBackspace,
                tag = "ime_backspace_key",
            )
        }
        BottomRow(
            strings = strings,
            actions = actions,
            layoutLabel = layoutLabel,
            onLayoutToggle = onLayoutToggle,
            page = page,
            onPage = onPage,
            micListening = micListening,
            commaLabel = ",",
            periodLabel = ".",
        )
    }
}

@Composable
private fun PersianRows(
    rows: List<List<Char>>,
    strings: ImeStrings,
    actions: ImePanelActions,
    onLayoutToggle: () -> Unit,
    layoutLabel: String,
    page: ImePage,
    onPage: (ImePage) -> Unit,
    micListening: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (row in rows.dropLast(1)) {
            KeyRow {
                for (ch in row) ImeKey(label = ch.toString(), modifier = Modifier.weight(1f), onClick = { actions.onKey(ch.toString()) })
            }
        }
        KeyRow {
            for (ch in rows.last()) ImeKey(label = ch.toString(), modifier = Modifier.weight(1f), onClick = { actions.onKey(ch.toString()) })
            ImeIconKey(
                icon = AppIcons.backspace(MaterialTheme.colorScheme.onSurface),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.25f),
                onClick = actions.onBackspace,
                tag = "ime_backspace_key",
            )
        }
        BottomRow(
            strings = strings,
            actions = actions,
            layoutLabel = layoutLabel,
            onLayoutToggle = onLayoutToggle,
            page = page,
            onPage = onPage,
            micListening = micListening,
            commaLabel = "،",
            periodLabel = ".",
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
    micListening: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (row in rows.dropLast(1)) {
            KeyRow {
                for (label in row) ImeKey(label = label, modifier = Modifier.weight(1f), onClick = { actions.onKey(label) })
            }
        }
        KeyRow {
            ImeKey(
                label = leftKey,
                modifier = Modifier.weight(1.5f),
                contentDescription = leftDesc,
                onClick = onLeftKey,
                tag = "ime_page_toggle",
            )
            for (label in rows.last()) ImeKey(label = label, modifier = Modifier.weight(1f), onClick = { actions.onKey(label) })
            ImeIconKey(
                icon = AppIcons.backspace(MaterialTheme.colorScheme.onSurface),
                contentDescription = strings.backspace(),
                modifier = Modifier.weight(1.4f),
                onClick = actions.onBackspace,
                tag = "ime_backspace_key",
            )
        }
        KeyRow {
            ImeKey(
                label = "ABC",
                modifier = Modifier.weight(1.5f),
                contentDescription = strings.letters(),
                onClick = onLetters,
                tag = "ime_letters_key",
            )
            ImeIconKey(
                icon = if (micListening) AppIcons.stop(MaterialTheme.colorScheme.onPrimary) else AppIcons.mic(MaterialTheme.colorScheme.onPrimary),
                contentDescription = if (micListening) strings.micStop() else strings.micStart(),
                modifier = Modifier.weight(1.1f),
                primary = true,
                onClick = actions.onMic,
                tag = "ime_mic_button",
            )
            ImeKey(label = " ", modifier = Modifier.weight(4f), contentDescription = strings.space(), onClick = actions.onSpace, tag = "ime_space_key")
            ImeIconKey(
                icon = AppIcons.enter(MaterialTheme.colorScheme.onPrimary),
                contentDescription = strings.enter(),
                modifier = Modifier.weight(1.4f),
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
    layoutLabel: String,
    onLayoutToggle: () -> Unit,
    page: ImePage,
    onPage: (ImePage) -> Unit,
    micListening: Boolean,
    commaLabel: String,
    periodLabel: String,
) {
    KeyRow {
        ImeKey(
            label = layoutLabel,
            modifier = Modifier.weight(1.25f),
            contentDescription = strings.switchLayout(),
            onClick = onLayoutToggle,
            tag = "ime_layout_key",
        )
        ImeKey(
            label = "?123",
            modifier = Modifier.weight(1.35f),
            contentDescription = strings.numbersKey(),
            onClick = { onPage(ImePage.Numbers) },
            tag = "ime_page_toggle",
        )
        ImeIconKey(
            icon = if (micListening) AppIcons.stop(MaterialTheme.colorScheme.onPrimary) else AppIcons.mic(MaterialTheme.colorScheme.onPrimary),
            contentDescription = if (micListening) strings.micStop() else strings.micStart(),
            modifier = Modifier.weight(1.15f),
            primary = true,
            onClick = actions.onMic,
            tag = "ime_mic_button",
        )
        ImeKey(label = commaLabel, modifier = Modifier.weight(0.85f), onClick = { actions.onKey(commaLabel) })
        ImeKey(label = " ", modifier = Modifier.weight(3.4f), contentDescription = strings.space(), onClick = actions.onSpace, tag = "ime_space_key")
        ImeKey(label = periodLabel, modifier = Modifier.weight(0.85f), onClick = { actions.onKey(periodLabel) })
        ImeIconKey(
            icon = AppIcons.enter(MaterialTheme.colorScheme.onPrimary),
            contentDescription = strings.enter(),
            modifier = Modifier.weight(1.45f),
            primary = true,
            onClick = actions.onEnter,
            tag = "ime_enter_key",
        )
    }
}

@Composable
private fun KeyRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ImeKey(
    label: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    onClick: () -> Unit,
    tag: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(cs.surfaceContainerLowest)
            .border(BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.7f)), RoundedCornerShape(6.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription; role = Role.Button } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp), color = cs.onSurface, maxLines = 1)
    }
}

@Composable
private fun ImeIconKey(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
    tag: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val bg = if (primary) cs.primary else cs.surfaceContainerLowest
    val fg = if (primary) cs.onPrimary else cs.onSurface
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .then(if (!primary) Modifier.border(BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.7f)), RoundedCornerShape(6.dp)) else Modifier)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .semantics { this.contentDescription = contentDescription; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, fg, Modifier.size(18.dp))
    }
}
