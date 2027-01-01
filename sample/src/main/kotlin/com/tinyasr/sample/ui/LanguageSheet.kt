package com.tinyasr.sample.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.TranslateLanguageInfo
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState

@Composable
internal fun LanguageSheet(state: MainUiState, actions: MainActions) {
    val catalog = remember { Language.catalog() }
    var query by rememberSaveable { mutableStateOf("") }
    val preferred = remember(catalog) {
        listOfNotNull(catalog.firstOrNull { it.code == "en" }, catalog.firstOrNull { it.code == "fa" })
    }
    val appLocale = LocalConfiguration.current.locales[0]
    val localizedNames = remember(appLocale, catalog) {
        catalog.associate { info ->
            info.code to runCatching { java.util.Locale.forLanguageTag(info.bcp47).getDisplayName(appLocale) }.getOrDefault("")
        }
    }
    val filtered = remember(query, catalog, localizedNames) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) catalog
        else catalog.filter {
            it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                it.code.lowercase().contains(q) || it.bcp47.lowercase().contains(q) || it.baseCode.lowercase().contains(q) ||
                localizedNames[it.code].orEmpty().lowercase().contains(q)
        }
    }
    val preferredCodes = remember(preferred) { preferred.map { it.code }.toSet() }
    FastSheet(onDismiss = actions.onDismissLanguageSheet) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(12.dp))
            SearchField(query, { query = it }, Modifier.fillMaxWidth(), tag = "language_search")
            Spacer(Modifier.height(8.dp))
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
                        SectionHeader(stringResource(R.string.preferred_languages), Modifier.padding(top = 12.dp, bottom = 4.dp, start = 4.dp))
                    }
                    items(preferred, key = { "preferred_${it.code}" }) { info ->
                        LanguageChoice(info, state, actions)
                    }
                    item(key = "all_header") {
                        SectionHeader(stringResource(R.string.all_languages), Modifier.padding(top = 14.dp, bottom = 4.dp, start = 4.dp))
                    }
                    items(filtered.filter { it.code !in preferredCodes }, key = { it.code }) { info ->
                        LanguageChoice(info, state, actions)
                    }
                } else {
                    if (filtered.isEmpty()) {
                        item(key = "no_results") {
                            Text(
                                stringResource(R.string.no_languages_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp, horizontal = 4.dp),
                            )
                        }
                    }
                    items(filtered, key = { it.code }) { info ->
                        LanguageChoice(info, state, actions)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TranslateLanguageSheet(state: MainUiState, actions: MainActions) {
    var query by rememberSaveable { mutableStateOf("") }
    val catalog = state.translationLanguages
    val preferred = remember(catalog) {
        listOfNotNull(catalog.firstOrNull { it.code == "en" }, catalog.firstOrNull { it.code == "fa" })
    }
    val appLocale = LocalConfiguration.current.locales[0]
    val localizedNames = remember(appLocale, catalog) {
        catalog.associate { info ->
            info.code to runCatching { java.util.Locale.forLanguageTag(info.bcp47).getDisplayName(appLocale) }.getOrDefault("")
        }
    }
    val filtered = remember(query, catalog, localizedNames) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) catalog
        else catalog.filter {
            it.displayName.lowercase().contains(q) || it.nativeName.lowercase().contains(q) ||
                it.code.lowercase().contains(q) || it.bcp47.lowercase().contains(q) ||
                it.aliases.any { a -> a.lowercase().contains(q) } ||
                localizedNames[it.code].orEmpty().lowercase().contains(q)
        }
    }
    val preferredCodes = remember(preferred) { preferred.map { it.code }.toSet() }
    FastSheet(onDismiss = actions.onDismissTranslateLanguageSheet) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("translate_language_sheet")) {
            Text(stringResource(R.string.translation_target_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(12.dp))
            SearchField(query, { query = it }, Modifier.fillMaxWidth(), tag = "translate_language_search")
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("translate_language_list")) {
                if (query.isBlank()) {
                    item(key = "auto") {
                        ChoiceRow(
                            title = stringResource(R.string.translation_target_auto),
                            subtitle = stringResource(R.string.translation_auto_label),
                            selected = state.translationTarget == Language.AUTO,
                            onClick = { actions.onSelectTranslationTarget(Language.AUTO) },
                            tag = "translate_language_row_auto",
                        )
                    }
                    item(key = "preferred_header") {
                        SectionHeader(stringResource(R.string.preferred_languages), Modifier.padding(top = 4.dp, bottom = 4.dp, start = 4.dp))
                    }
                    items(preferred, key = { "preferred_${it.code}" }) { info ->
                        TranslateChoice(info, state, actions)
                    }
                    item(key = "all_header") {
                        SectionHeader(stringResource(R.string.all_languages), Modifier.padding(top = 14.dp, bottom = 4.dp, start = 4.dp))
                    }
                    items(filtered.filter { it.code !in preferredCodes }, key = { it.code }) { info ->
                        TranslateChoice(info, state, actions)
                    }
                } else {
                    if (filtered.isEmpty()) {
                        item(key = "no_results") {
                            Text(
                                stringResource(R.string.no_languages_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp, horizontal = 4.dp),
                            )
                        }
                    }
                    items(filtered, key = { it.code }) { info -> TranslateChoice(info, state, actions) }
                }
            }
        }
    }
}

@Composable
private fun LanguageChoice(info: LanguageInfo, state: MainUiState, actions: MainActions) {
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
        rtlTitle = Transcript.isRtl(info.nativeName),
    )
}

@Composable
private fun TranslateChoice(info: TranslateLanguageInfo, state: MainUiState, actions: MainActions) {
    ChoiceRow(
        title = info.nativeName,
        subtitle = info.displayName + " · " + info.bcp47,
        selected = state.translationTarget.code == info.code,
        onClick = { actions.onSelectTranslationTarget(Language.of(info.code)) },
        tag = "translate_language_row_${info.code}",
        rtlTitle = Transcript.isRtl(info.nativeName),
    )
}

@Composable
internal fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, tag: String = "language_search") {
    val cs = MaterialTheme.colorScheme
    val searchDesc = stringResource(R.string.search_languages)
    val clearDesc = stringResource(R.string.clear_search_desc)
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(cs.surfaceVariant)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(AppIcons.search(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.weight(1f).testTag(tag).semantics { contentDescription = searchDesc },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(stringResource(R.string.search_languages), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).clickable { onValueChange("") }.semantics { contentDescription = clearDesc },
                contentAlignment = Alignment.Center,
            ) {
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
            .height(56.dp)
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) cs.primaryContainer.copy(alpha = 0.7f) else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.Button)
            .testTag(tag)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        if (selected) {
            AppIcon(AppIcons.check(cs.primary), cs.primary, Modifier.size(22.dp), contentDescription = selectedDesc)
        } else {
            Spacer(Modifier.size(22.dp))
        }
    }
}
