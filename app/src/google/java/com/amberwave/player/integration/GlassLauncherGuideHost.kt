package com.amberwave.player.integration

import android.app.Application

/** GoogleRelease uses the release Launcher SDK's built-in guide. */
internal object GlassLauncherGuideHost {
    fun install(@Suppress("UNUSED_PARAMETER") application: Application) = Unit
    fun onSdkInitialized() = Unit
}
