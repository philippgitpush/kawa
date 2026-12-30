package com.philippgitpush.kawa.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.PerfOverlayPrefs
import com.philippgitpush.kawa.data.RequestOverlayPrefs
import com.philippgitpush.kawa.data.UpdatePrefs
import com.philippgitpush.kawa.data.t

internal enum class AdvancedSetting(val titleKey: String, val section: Boolean = false) {
    OVERLAYS("settings.overlays", section = true),
    PERFORMANCE("settings.performance_overlay"),
    REQUESTS("settings.request_overlay"),
    ERRORS("settings.error_reports"),
    SIMULATE("settings.simulate_update"),
    FORCE("settings.force_update"),
    DEVELOPMENT("settings.development", section = true),
    CAPTCHA("settings.captcha_preview");

    val focusIndex: Int get() = actionIndices.indexOf(ordinal)

    companion object {
        val actionIndices = values().filterNot { it.section }.map { it.ordinal }
        val sectionIndices = values().filter { it.section }.map { it.ordinal }.toSet()
    }
}

@Composable
internal fun AdvancedSettingsRow(
    setting: AdvancedSetting,
    modifier: Modifier,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onSimulateUpdate: (Boolean) -> Unit,
    onForceUpdate: () -> Unit,
    onCaptcha: () -> Unit,
) {
    val checked = when (setting) {
        AdvancedSetting.PERFORMANCE -> PerfOverlayPrefs.enabled.value
        AdvancedSetting.REQUESTS -> RequestOverlayPrefs.enabled.value
        AdvancedSetting.ERRORS -> ErrorReports.enabled.value
        AdvancedSetting.SIMULATE -> UpdatePrefs.simulateEnabled.value
        else -> null
    }
    SettingsActionRow(
        title = t(setting.titleKey),
        subtitle = t(setting.titleKey + "_subtitle"),
        icon = when (setting) {
            AdvancedSetting.PERFORMANCE -> KawaIcons.Settings
            AdvancedSetting.REQUESTS -> KawaIcons.Server
            else -> KawaIcons.AlertTriangle
        },
        checked = checked,
        onClick = {
            when (setting) {
                AdvancedSetting.PERFORMANCE -> PerfOverlayPrefs.setEnabled(checked != true)
                AdvancedSetting.REQUESTS -> RequestOverlayPrefs.setEnabled(checked != true)
                AdvancedSetting.ERRORS -> ErrorReports.setEnabled(checked != true)
                AdvancedSetting.SIMULATE -> onSimulateUpdate(checked != true)
                AdvancedSetting.FORCE -> onForceUpdate()
                AdvancedSetting.CAPTCHA -> onCaptcha()
                AdvancedSetting.OVERLAYS, AdvancedSetting.DEVELOPMENT -> Unit
            }
        },
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    )
}
