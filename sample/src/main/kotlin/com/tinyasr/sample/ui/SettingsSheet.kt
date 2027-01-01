package com.tinyasr.sample.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tinyasr.android.Language
import com.tinyasr.android.RecognitionMode
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.InstalledModelInfo
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState
import com.tinyasr.sample.presentation.ModelUpdateUi
import com.tinyasr.sample.presentation.PreparationUi

private data class SettingNote(val titleRes: Int, val bodyRes: Int)

@Composable
internal fun SettingsSheet(state: MainUiState, actions: MainActions) {
    val cs = MaterialTheme.colorScheme
    var note by remember { mutableStateOf<SettingNote?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<InstalledModelInfo?>(null) }
    val settings = state.settings
    val updating = state.modelUpdate is ModelUpdateUi.Checking || state.modelUpdate is ModelUpdateUi.Updating
    val updatingApply = state.modelUpdate is ModelUpdateUi.Updating
    val updateBusy = state.recording || state.transcribingFile || state.translating || state.preparation is PreparationUi.Preparing
    val clearBusy = state.recording || state.transcribingFile || updatingApply
    val targetInfo = state.translationLanguages.firstOrNull { it.code == state.translationTarget.code }
    val targetLabel = if (state.translationTarget == Language.AUTO) stringResource(R.string.translation_target_auto)
        else targetInfo?.nativeName ?: state.translationTarget.code.uppercase()
    FastSheet(heightFraction = 0.92f, onDismiss = actions.onDismissSettings) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))

            // Appearance
            SectionHeader(stringResource(R.string.section_appearance), Modifier.padding(top = 14.dp, bottom = 4.dp))
            SettingRow(
                title = stringResource(R.string.theme_title),
                summary = stringResource(R.string.theme_summary),
                infoTag = "info_theme",
                onInfo = { note = SettingNote(R.string.theme_title, R.string.theme_info) },
            ) {
                val modes = listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark)
                NeoSegmented(
                    options = listOf(
                        stringResource(R.string.theme_system) to "theme_system",
                        stringResource(R.string.theme_light) to "theme_light",
                        stringResource(R.string.theme_dark) to "theme_dark",
                    ),
                    selectedIndex = modes.indexOf(state.themeMode).coerceAtLeast(0),
                    onSelect = { actions.onSetThemeMode(modes[it]) },
                )
            }
            Hairline()

            // Recognition
            SectionHeader(stringResource(R.string.section_recognition), Modifier.padding(top = 14.dp, bottom = 4.dp))
            SwitchRow(
                title = stringResource(R.string.paragraphing_title),
                summary = stringResource(R.string.paragraphing_summary),
                checked = settings.paragraphing,
                onChange = actions.onToggleParagraphing,
                switchTag = "switch_paragraphing",
                infoTag = "info_paragraphing",
                onInfo = { note = SettingNote(R.string.paragraphing_title, R.string.paragraphing_info) },
            )
            Hairline()
            SwitchRow(
                title = stringResource(R.string.lowcpu_title),
                summary = stringResource(R.string.lowcpu_summary),
                checked = settings.lowCpu,
                onChange = actions.onToggleLowCpu,
                switchTag = "switch_lowcpu",
                infoTag = "info_lowcpu",
                onInfo = { note = SettingNote(R.string.lowcpu_title, R.string.lowcpu_info) },
            )
            Hairline()
            SettingRow(
                title = stringResource(R.string.recognition_mode_title),
                summary = stringResource(R.string.recognition_mode_summary),
                infoTag = "info_recognition_mode",
                onInfo = { note = SettingNote(R.string.recognition_mode_title, R.string.recognition_mode_info) },
            ) {
                val modes = listOf(RecognitionMode.Fast, RecognitionMode.Balanced, RecognitionMode.Accurate)
                NeoSegmented(
                    options = listOf(
                        stringResource(R.string.mode_fast) to "mode_fast",
                        stringResource(R.string.mode_balanced) to "mode_balanced",
                        stringResource(R.string.mode_accurate) to "mode_accurate",
                    ),
                    selectedIndex = modes.indexOf(settings.recognitionMode).coerceAtLeast(0),
                    onSelect = { actions.onSetRecognitionMode(modes[it]) },
                )
            }
            Hairline()
            StepperRow(
                title = stringResource(R.string.beam_title),
                summary = stringResource(R.string.beam_summary),
                valueText = if (settings.beamWidth == 0) stringResource(R.string.beam_default) else settings.beamWidth.toString(),
                canMinus = settings.beamWidth > 0,
                canPlus = settings.beamWidth < 8,
                onMinus = { actions.onSetBeam((settings.beamWidth - 1).coerceAtLeast(0)) },
                onPlus = { actions.onSetBeam((settings.beamWidth + 1).coerceAtMost(8)) },
                tag = "beam",
                infoTag = "info_beam",
                onInfo = { note = SettingNote(R.string.beam_title, R.string.beam_info) },
            )
            Hairline()
            StepperRow(
                title = stringResource(R.string.threads_title),
                summary = stringResource(R.string.threads_summary),
                valueText = if (settings.threads == 0) stringResource(R.string.threads_auto) else settings.threads.toString(),
                canMinus = settings.threads > 0,
                canPlus = settings.threads < 8,
                onMinus = { actions.onSetThreads((settings.threads - 1).coerceAtLeast(0)) },
                onPlus = { actions.onSetThreads((settings.threads + 1).coerceAtMost(8)) },
                tag = "threads",
                infoTag = "info_threads",
                onInfo = { note = SettingNote(R.string.threads_title, R.string.threads_info) },
            )
            Hairline()

            // Optional translation
            SectionHeader(stringResource(R.string.section_translation), Modifier.padding(top = 14.dp, bottom = 4.dp))
            SwitchRow(
                title = stringResource(R.string.translation_enable_title),
                summary = stringResource(R.string.translation_enable_summary),
                checked = state.translationEnabled,
                onChange = actions.onToggleTranslation,
                switchTag = "switch_translation",
                infoTag = "info_translation",
                onInfo = { note = SettingNote(R.string.translation_enable_title, R.string.translation_info) },
                switchEnabled = !updating,
            )
            Hairline()
            SettingRow(
                title = stringResource(R.string.translation_target_title),
                summary = stringResource(R.string.translation_target_summary),
                infoTag = "info_translation_target",
                onInfo = { note = SettingNote(R.string.translation_target_title, R.string.translation_info) },
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(cs.surfaceVariant)
                        .clickable(enabled = state.translationLanguages.isNotEmpty() && !updating, role = Role.Button, onClick = actions.onTranslationTargetClick)
                        .testTag("translation_target_row")
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(targetLabel, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                    AppIcon(AppIcons.chevronDown(cs.onSurfaceVariant), cs.onSurfaceVariant, Modifier.size(20.dp))
                }
            }
            Hairline()

            // App language
            SectionHeader(stringResource(R.string.section_app_language), Modifier.padding(top = 14.dp, bottom = 4.dp))
            SettingRow(
                title = stringResource(R.string.language_title),
                summary = stringResource(R.string.app_language_summary),
                infoTag = "info_app_language",
                onInfo = { note = SettingNote(R.string.language_title, R.string.app_language_info) },
            ) {
                val langs = listOf(AppLanguage.English, AppLanguage.Persian)
                NeoSegmented(
                    options = listOf(
                        stringResource(R.string.language_english) to "app_language_en",
                        stringResource(R.string.language_persian) to "app_language_fa",
                    ),
                    selectedIndex = langs.indexOf(state.appLanguage).coerceAtLeast(0),
                    onSelect = { actions.onSetAppLanguage(langs[it]) },
                )
            }
            Hairline()

            // Voice keyboard
            SectionHeader(stringResource(R.string.section_keyboard), Modifier.padding(top = 14.dp, bottom = 4.dp))
            SwitchRow(
                title = stringResource(R.string.keyboard_number_row_title),
                summary = stringResource(R.string.keyboard_number_row_summary),
                checked = state.keyboardNumberRow,
                onChange = actions.onToggleKeyboardNumberRow,
                switchTag = "switch_keyboard_number_row",
                infoTag = "info_keyboard_number_row",
                onInfo = { note = SettingNote(R.string.keyboard_number_row_title, R.string.keyboard_number_row_info) },
            )
            Hairline()
            SettingRow(
                title = stringResource(R.string.keyboard_title),
                summary = stringResource(R.string.keyboard_summary),
                infoTag = "info_keyboard",
                onInfo = { note = SettingNote(R.string.keyboard_title, R.string.keyboard_info) },
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlineButton(
                        text = stringResource(R.string.enable_keyboard),
                        icon = AppIcons.keyboard(cs.primary),
                        onClick = actions.onEnableKeyboard,
                        modifier = Modifier.testTag("enable_keyboard"),
                    )
                    OutlineButton(
                        text = stringResource(R.string.pick_keyboard),
                        icon = null,
                        onClick = actions.onPickKeyboard,
                        modifier = Modifier.testTag("pick_keyboard"),
                    )
                }
            }
            Hairline()

            // Model updates
            SectionHeader(stringResource(R.string.section_model_updates), Modifier.padding(top = 14.dp, bottom = 4.dp))
            SwitchRow(
                title = stringResource(R.string.model_updates_auto_title),
                summary = stringResource(R.string.model_updates_auto_summary),
                checked = state.autoModelUpdates,
                onChange = actions.onToggleAutoModelUpdates,
                switchTag = "switch_auto_model_updates",
                infoTag = "info_model_updates",
                onInfo = { note = SettingNote(R.string.model_updates_auto_title, R.string.model_updates_info) },
                switchEnabled = !updatingApply,
            )
            Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp)) {
                Text(
                    stringResource(R.string.model_updates_channel_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                NeoSegmented(
                    options = listOf(
                        stringResource(R.string.model_updates_channel_stable) to "update_channel_stable",
                        stringResource(R.string.model_updates_channel_beta) to "update_channel_beta",
                    ),
                    selectedIndex = if (state.updateChannel == UpdateChannel.Beta) 1 else 0,
                    onSelect = { index -> actions.onSetUpdateChannel(if (index == 1) UpdateChannel.Beta else UpdateChannel.Stable) },
                    enabled = !updatingApply,
                )
                Text(
                    stringResource(R.string.model_updates_channel_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Hairline()
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                val updating = state.modelUpdate is ModelUpdateUi.Checking || state.modelUpdate is ModelUpdateUi.Updating
                AccentButton(
                    text = stringResource(R.string.model_updates_check),
                    icon = null,
                    onClick = actions.onCheckModelUpdates,
                    enabled = !updating && !updateBusy,
                    tag = "check_model_updates",
                )
                if (updateBusy && !updating) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.model_updates_busy),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("model_updates_busy_hint"),
                    )
                }
                ModelUpdateStatus(state.modelUpdate)
            }
            Hairline()

            // Model storage
            SectionHeader(stringResource(R.string.section_model_storage), Modifier.padding(top = 14.dp, bottom = 4.dp))
            val fileCount = if (state.cache.installedAssets > 0) state.cache.installedAssets else state.cache.installedPacks
            Text(
                pluralStringResource(R.plurals.models_installed_count, fileCount, fileCount, Transcript.formatBytes(state.cache.bytes)),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                modifier = Modifier.testTag("cache_info"),
            )
            val hasCache = state.cache.bytes > 0L || state.cache.installedAssets > 0 || state.cache.installedPacks > 0
            if (state.installedModels.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.installed_models_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                    modifier = Modifier.testTag("installed_models_title"),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.installed_models_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Column(Modifier.fillMaxWidth().testTag("installed_models_list")) {
                    for (asset in state.installedModels) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag("installed_model_${asset.assetId}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(asset.displayName, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    asset.kind + " · " + Transcript.formatBytes(asset.bytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            GhostIconButton(
                                icon = AppIcons.close(cs.onSurfaceVariant),
                                tint = cs.onSurfaceVariant,
                                contentDescription = stringResource(R.string.delete_model_desc, asset.displayName),
                                onClick = { pendingDelete = asset },
                                tag = "delete_model_${asset.assetId}",
                                enabled = !clearBusy,
                            )
                        }
                    }
                }
            }
            val canClear = hasCache && !clearBusy
            GhostTextButton(
                text = stringResource(R.string.clear_models),
                onClick = { confirmClear = true },
                enabled = canClear,
                color = if (canClear) cs.error else cs.onSurfaceVariant,
                modifier = Modifier.testTag("clear_models").padding(top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            Hairline()
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().testTag("about_block")) {
                Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.testTag("about_text"))
                Spacer(Modifier.height(3.dp))
                Text(stringResource(R.string.about_author), style = MaterialTheme.typography.labelMedium, color = cs.onSurface, modifier = Modifier.testTag("about_author"))
                GhostTextButton(
                    text = stringResource(R.string.about_github),
                    onClick = actions.onOpenGithub,
                    color = cs.primary,
                    modifier = Modifier.testTag("about_github").padding(top = 2.dp),
                )
            }
        }
    }
    note?.let { n ->
        val title = stringResource(R.string.setting_info_title) + " · " + stringResource(n.titleRes)
        val body = stringResource(n.bodyRes)
        Dialog(onDismissRequest = { note = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cs.surface)
                    .padding(22.dp)
                    .testTag("setting_info_dialog"),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Spacer(Modifier.height(10.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.testTag("setting_info_text"))
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GhostTextButton(
                        text = stringResource(R.string.got_it),
                        onClick = { note = null },
                        color = cs.primary,
                        modifier = Modifier.testTag("setting_info_confirm"),
                    )
                }
            }
        }
    }
    if (confirmClear) {
        val count = if (state.cache.installedAssets > 0) state.cache.installedAssets else state.cache.installedPacks
        Dialog(onDismissRequest = { confirmClear = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cs.surface)
                    .padding(22.dp)
                    .testTag("clear_models_dialog"),
            ) {
                Text(stringResource(R.string.clear_models_confirm_title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.clear_models_confirm_body, count, Transcript.formatBytes(state.cache.bytes)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.testTag("clear_models_dialog_text"),
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GhostTextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { confirmClear = false },
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("clear_models_cancel"),
                    )
                    Spacer(Modifier.width(8.dp))
                    GhostTextButton(
                        text = stringResource(R.string.clear_models),
                        onClick = { confirmClear = false; actions.onClearModels() },
                        color = cs.error,
                        modifier = Modifier.testTag("clear_models_confirm"),
                    )
                }
            }
        }
    }

    pendingDelete?.let { asset ->
        Dialog(onDismissRequest = { pendingDelete = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cs.surface)
                    .padding(22.dp)
                    .testTag("delete_model_dialog"),
            ) {
                Text(
                    stringResource(R.string.delete_model_confirm_title, asset.displayName),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.delete_model_confirm_body, asset.displayName, Transcript.formatBytes(asset.bytes)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.testTag("delete_model_dialog_text"),
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GhostTextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { pendingDelete = null },
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("delete_model_cancel"),
                    )
                    Spacer(Modifier.width(8.dp))
                    GhostTextButton(
                        text = stringResource(R.string.delete),
                        onClick = { val id = asset.assetId; pendingDelete = null; actions.onDeleteInstalledAsset(id) },
                        color = cs.error,
                        modifier = Modifier.testTag("delete_model_confirm"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelUpdateStatus(update: ModelUpdateUi) {
    val cs = MaterialTheme.colorScheme
    val text: String? = modelUpdateStatusText(update)
    if (text != null) {
        Spacer(Modifier.height(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (update is ModelUpdateUi.Failed) cs.error else cs.onSurfaceVariant,
            modifier = Modifier.testTag("model_update_status").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        )
    }
    if (update is ModelUpdateUi.Updating) {
        Spacer(Modifier.height(8.dp))
        val fraction = update.progress?.overallFraction
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).testTag("model_update_progress"),
                color = cs.primary,
                trackColor = cs.surfaceVariant,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).testTag("model_update_progress"),
                color = cs.primary,
                trackColor = cs.surfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    summary: String,
    infoTag: String,
    onInfo: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val infoDesc = stringResource(R.string.setting_info_title)
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
            GhostIconButton(
                icon = AppIcons.info(cs.onSurfaceVariant),
                tint = cs.onSurfaceVariant,
                contentDescription = "$infoDesc: $title",
                onClick = onInfo,
                tag = infoTag,
            )
        }
        Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    switchTag: String,
    infoTag: String,
    onInfo: () -> Unit,
    switchEnabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val infoDesc = stringResource(R.string.setting_info_title)
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
            GhostIconButton(
                icon = AppIcons.info(cs.onSurfaceVariant),
                tint = cs.onSurfaceVariant,
                contentDescription = "$infoDesc: $title",
                onClick = onInfo,
                tag = infoTag,
            )
            NeoSwitch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(switchTag), enabled = switchEnabled)
        }
        Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, end = 8.dp))
    }
}

@Composable
private fun StepperRow(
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
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
            GhostIconButton(
                icon = AppIcons.info(cs.onSurfaceVariant),
                tint = cs.onSurfaceVariant,
                contentDescription = "$infoDesc: $title",
                onClick = onInfo,
                tag = infoTag,
            )
            GhostIconButton(
                icon = AppIcons.minus(if (canMinus) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f)),
                tint = if (canMinus) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.35f),
                contentDescription = decDesc,
                onClick = onMinus,
                tag = "${tag}_minus",
                enabled = canMinus,
                modifier = Modifier.size(40.dp),
            )
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 58.dp).testTag("${tag}_value"),
            )
            GhostIconButton(
                icon = AppIcons.plus(if (canPlus) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f)),
                tint = if (canPlus) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.35f),
                contentDescription = incDesc,
                onClick = onPlus,
                tag = "${tag}_plus",
                enabled = canPlus,
                modifier = Modifier.size(40.dp),
            )
        }
        Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, end = 8.dp))
    }

}
