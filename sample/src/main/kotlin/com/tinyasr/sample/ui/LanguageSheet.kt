package com.tinyasr.sample.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LanguageSheet(state: MainUiState, actions: MainActions) {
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
        containerColor = cs.background,
        contentColor = cs.onSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(width = 34.dp, height = 3.dp, color = cs.outlineVariant) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f).padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            Spacer(Modifier.height(12.dp))
            SearchField(query, { query = it }, Modifier.fillMaxWidth())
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
                        SectionHeader(stringResource(R.string.preferred_languages), Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    items(preferred, key = { "preferred_${it.code}" }) { info ->
                        LanguageChoice(info, state, actions)
                    }
                    item(key = "all_header") {
                        SectionHeader(stringResource(R.string.all_languages), Modifier.padding(top = 14.dp, bottom = 4.dp))
                    }
                    items(filtered.filter { it.code !in preferredCodes }, key = { it.code }) { info ->
                        LanguageChoice(info, state, actions)
                    }
                } else {
                    if (filtered.isEmpty()) {
                        item(key = "no_results") {
                            Text(
                                stringResource(R.string.search_languages),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp),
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
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val searchDesc = stringResource(R.string.search_languages)
    val clearDesc = stringResource(R.string.clear_search_desc)
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(cs.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(AppIcons.search(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.weight(1f).testTag("language_search").semantics { contentDescription = searchDesc },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(stringResource(R.string.search_languages), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            Box(
                Modifier.size(22.dp).clip(CircleShape).clickable { onValueChange("") }.semantics { contentDescription = clearDesc },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcons.close(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(15.dp))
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
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) cs.primaryContainer.copy(alpha = 0.65f) else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.Button)
            .padding(vertical = 10.dp, horizontal = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (rtlTitle) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        if (selected) {
            AppIcon(AppIcons.check(cs.primary), cs.primary, Modifier.size(18.dp), contentDescription = selectedDesc)
        } else {
            Spacer(Modifier.size(18.dp))
        }
    }
}
