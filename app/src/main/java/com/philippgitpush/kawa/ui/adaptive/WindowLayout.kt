package com.philippgitpush.kawa.ui

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun isHandheld(): Boolean {
    val configuration = LocalConfiguration.current
    val packageManager = LocalContext.current.packageManager
    val hasLeanback = remember(packageManager) { packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val isTv = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    return !isTv && !hasLeanback
}

@Composable
internal fun isHandheldPortrait(): Boolean =
    isHandheld() && LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT

@Composable
internal fun usePortraitScreenLayout(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
        (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) != Configuration.UI_MODE_TYPE_TELEVISION
}
