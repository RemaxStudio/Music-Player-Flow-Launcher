package com.amberwave.player.integration

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.amberwave.player.HostActivity
import com.amberwave.player.BuildConfig
import com.amberwave.player.glass.GlassSdk
import com.remax.launcherguide.LauncherGuide
import com.remax.launcherguide.LauncherGuideHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** LocalDebug only: the guide AAR depends on this contract, not on Novi or remax-core. */
internal object GlassLauncherGuideHost : LauncherGuideHost {
    private lateinit var application: Application
    @Volatile private var remoteUpdated = false
    private var sdkInitialized = false
    private var adjustRequested = false
    private var adjustInitialized = false

    fun install(app: Application) {
        application = app
        GlassSdk.setRemoteConfigUpdatedListener { remoteUpdated = true }
        LauncherGuide.install(app, this)
    }

    fun onSdkInitialized() {
        sdkInitialized = true
        initializeAdjustIfRequested()
    }

    override fun configureSplash(mode: String, customSplashActivity: String, listener: (Boolean, String) -> Unit) =
        GlassSdk.configureSplash(mode, customSplashActivity, listener)

    override fun createSplashSession(activity: Activity) = GlassSdk.createSplashSession(activity)
    override fun onSplashResume() = GlassSdk.onSplashResume()
    override fun onSplashPause() = GlassSdk.onSplashPause()
    override fun disposeSplashSession() = GlassSdk.disposeSplashSession()
    override fun finishSplash(openGame: Boolean, listener: (Boolean) -> Unit) = GlassSdk.finishSplash(openGame, listener)
    override fun isDefaultLauncher() = GlassSdk.isDefaultLauncher()
    override fun isDefaultLauncherSettingsPending() = GlassSdk.isDefaultLauncherSettingsPending()
    override fun openDefaultLauncherSettings(
        source: String, allowHomeChange: Boolean, listener: (String, Boolean, Boolean, String?) -> Unit,
    ) = GlassSdk.openDefaultLauncherSettings(source, allowHomeChange, listener)

    override fun isPaidUser() = GlassSdk.isPaidUser()
    override fun getAttribution(timeoutMillis: Long, listener: (Boolean, Boolean) -> Unit) =
        GlassSdk.getAttribution(timeoutMillis, listener)
    override fun cancelAttribution() = GlassSdk.cancelAttribution()

    // The guide owns consent timing; native initialization may complete before or after it.
    override fun initAdjust() {
        adjustRequested = true
        initializeAdjustIfRequested()
    }

    private fun initializeAdjustIfRequested() {
        if (sdkInitialized && adjustRequested && !adjustInitialized) {
            adjustInitialized = true
            GlassSdk.initAdjust()
        }
    }

    override fun openMainActivity() = openGuideDestination(isPaidUser())

    /**
     * The guide calls this after finishSplash(false), including its failure fallback.
     * Paid users should enter music after setup; ordinary HOME navigation still belongs to Glass.
     */
    internal fun openGuideDestination(paidUser: Boolean) {
        if (paidUser) {
            application.startActivity(
                createHomeIntent(application).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } else {
            GlassSdk.openMainActivity()
        }
    }
    override fun openPrivacyPolicy() = openLegalPage(BuildConfig.PRIVACY_POLICY_URL)
    override fun openTermsOfService() = openLegalPage(BuildConfig.TERMS_OF_SERVICE_URL)
    override fun createHomeIntent(context: Context) = Intent(context, HostActivity::class.java)

    private fun openLegalPage(url: String) {
        if (url.isBlank()) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { application.startActivity(intent) }
            .onFailure { Log.w("MusicGuide", "Unable to open legal page", it) }
    }

    // Glass exposes an update callback and cached getters, but no readiness getter.
    // A cached onboarding value is usable immediately, including on offline cold starts.
    override fun isRemoteConfigReady(): Boolean = remoteUpdated ||
        GlassSdk.getRemoteString("launcher_onboarding_config", "").isNotBlank()

    override suspend fun getRemoteString(key: String): String? = withContext(Dispatchers.Main.immediate) {
        var value = GlassSdk.getRemoteString(key, "")
        // The guide cancels this wait at loading_max_wait_time (10 seconds by default).
        while (value.isBlank() && !isRemoteConfigReady()) {
            delay(100)
            value = GlassSdk.getRemoteString(key, "")
        }
        value.takeIf { it.isNotBlank() }
    }

    override fun reportEvent(eventName: String, params: Map<String, Any>) = GlassSdk.trackEvent(eventName, params)
}
