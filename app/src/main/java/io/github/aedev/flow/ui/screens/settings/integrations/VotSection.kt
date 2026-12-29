package io.github.aedev.flow.ui.screens.settings.integrations

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.vot.VotConfig
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import io.github.aedev.flow.ui.components.settings.choice
import io.github.aedev.flow.ui.components.settings.switch
import io.github.aedev.flow.ui.components.shared.FlowChoice
import io.github.aedev.flow.ui.components.shared.FlowChoiceDialog
import io.github.aedev.flow.ui.screens.settings.index.IntegrationsIndex

internal fun SettingsListScope.votSection(
    viewModel: IntegrationsViewModel,
    enabled: Boolean,
    targetLang: String,
    voiceVolume: Int,
    originalVolume: Int,
    onPickTargetLang: () -> Unit,
    onPickVoiceVolume: () -> Unit,
    onPickOriginalVolume: () -> Unit,
) {
    group(key = "integrations.vot.group", header = R.string.vot_settings_title) {
        switch(
            IntegrationsIndex.vot,
            viewModel.votEnabled,
            viewModel::setVotEnabled,
            icon = Icons.Outlined.Translate,
        )
        switch(
            IntegrationsIndex.votAutoTranslate,
            viewModel.votAutoTranslate,
            viewModel::setVotAutoTranslate,
            enabled = enabled,
        )
        choice(IntegrationsIndex.votTargetLang, onClick = onPickTargetLang, enabled = enabled) {
            votLanguageLabel(targetLang)
        }
        choice(IntegrationsIndex.votVolume, onClick = onPickVoiceVolume, enabled = enabled) {
            "$voiceVolume%"
        }
        choice(IntegrationsIndex.votOriginalVolume, onClick = onPickOriginalVolume, enabled = enabled) {
            "$originalVolume%"
        }
        switch(
            IntegrationsIndex.votUseWorker,
            viewModel.votUseWorker,
            viewModel::setVotUseWorker,
            enabled = enabled,
        )
    }
}

internal fun votLanguageLabel(code: String): String =
    VotConfig.SUPPORTED_TARGET_LANGS.firstOrNull { it.first == code }?.second ?: code

@Composable
internal fun VotTargetLangDialog(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    FlowChoiceDialog(
        title = stringResource(R.string.vot_target_lang_title),
        options = VotConfig.SUPPORTED_TARGET_LANGS.map { (code, name) -> FlowChoice(code, name) },
        selected = current,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun VotPercentDialog(
    title: String,
    current: Int,
    options: List<Int>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    FlowChoiceDialog(
        title = title,
        options = options.map { FlowChoice(it, "$it%") },
        selected = current,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}
