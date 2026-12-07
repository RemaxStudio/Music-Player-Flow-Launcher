package com.amberwave.player

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.amberwave.player.glass.GlassSdk
import com.amberwave.player.integration.GlassLauncherGuideHost
import com.remax.launcherguide.LauncherGuide
import com.remax.launcherguide.LauncherGuideHost
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic attribution/config live only in androidTest. All settings and HOME changes are real. */
@RunWith(AndroidJUnit4::class)
class LauncherGuideFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as AmberPlayerApp
    private val device = UiDevice.getInstance(instrumentation)
    private val label get() = app.applicationInfo.loadLabel(app.packageManager).toString()
    private val evidence = File(app.getExternalFilesDir(null), "launcher-guide-flow").apply { mkdirs() }

    @Test fun missingRemoteConfigUsesLegacyAndCancelReturnsToContent() = flow(null) {
        startGuide("guideLegacyContinue")
        capture("legacy-default")
        click("guideLegacyContinue")
        awaitSettings()
        device.pressBack()
        awaitContent()
        capture("legacy-cancel-content")
    }

    @Test fun legacySkipReturnsToContentWithoutSecondWelcome() = flow(false) {
        startGuide("guideLegacySkip")
        click("guideLegacySkip")
        awaitContent()
    }

    @Test fun newSkipShowsRetentionAndNoThanksReturnsToContent() = flow(true) {
        startGuide("guideContinue")
        assertTrue(device.hasObject(By.res(app.packageName, "guideVoice")))
        await("Guide text animation did not finish") {
            var revealed = false
            instrumentation.runOnMainSync {
                val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
                val text = activity?.findViewById<TextView>(com.remax.launcherguide.R.id.guideBubble)?.text
                revealed = text != null && (text !is Spanned || text.getSpans(0, text.length, ForegroundColorSpan::class.java).isEmpty())
            }
            revealed
        }
        capture("new-guide")
        click("guideSkip")
        awaitView("guideNoThanks")
        capture("new-retention")
        click("guideNoThanks")
        awaitContent()
        capture("new-no-thanks-content")
    }

    @Test fun newCancelThenRetryCancelReturnsToContent() = flow(true) {
        startGuide("guideContinue")
        click("guideContinue")
        awaitSettings()
        device.pressBack()
        click("guideTryItNow")
        awaitSettings()
        device.pressBack()
        awaitContent()
        instrumentation.runOnMainSync { assertFalse(GlassSdk.isDefaultLauncherSettingsPending()) }
    }

    @Test fun paidSetDefaultOpensContentAndHomeStillOpensDesktop() = flow(true) {
        startGuide("guideContinue")
        chooseDefault("guideContinue")
        awaitContent()
        instrumentation.runOnMainSync { assertFalse(GlassSdk.isDefaultLauncherSettingsPending()) }
        capture("paid-set-default-content")
        device.pressHome()
        reopenFromDesktop("new")
    }

    @Test fun paidLegacySetDefaultOpensContentAfterHint() = flow(null) {
        // Paid attribution with missing remote config uses the legacy guide UI.
        startGuide("guideLegacyContinue")
        chooseDefault("guideLegacyContinue")
        click("guideGotIt")
        awaitContent()
        capture("paid-legacy-set-default-content")
    }

    @Test fun legacySetDefaultShowsHintThenDesktopAndIconReturnsToContent() = flow(false) {
        startGuide("guideLegacyContinue")
        chooseDefault("guideLegacyContinue")
        awaitView("guideGotIt")
        capture("legacy-home-hint")
        click("guideGotIt")
        reopenFromDesktop("legacy")
    }

    private fun startGuide(next: String) {
        val intent = requireNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        instrumentation.runOnMainSync { app.startActivity(intent) }
        awaitView("guideGetStarted")
        capture("welcome")
        click("guideGetStarted")
        awaitView(next, 20_000)
    }

    private fun chooseDefault(button: String) {
        click(button)
        awaitSettings()
        capture("system-home-selection")
        device.findObject(By.res("android", "title").text(label)).click()
        await("HOME role not granted") { homeHolders() == listOf(app.packageName) }
        if (device.currentPackageName != app.packageName) device.pressBack()
    }

    private fun reopenFromDesktop(prefix: String) {
        await("SDK desktop did not resume", 30_000) {
            resumed().any { it !is HostActivity && it.javaClass.name != "com.remax.launcherguide.LauncherGuideActivity" && it.packageName == app.packageName }
        }
        device.pressHome()
        requireNotNull(device.wait(Until.findObject(By.text(label)), 30_000)) { "Music desktop icon missing" }
        // This delivery shows its own first-use Home App hint above the desktop.
        // The first tap dismisses that overlay; the next tap opens the app icon.
        val homeHint = By.text("Tap Home App, then select your previous Home app in Settings.")
        if (device.hasObject(homeHint)) {
            capture("$prefix-desktop-home-tip")
            requireNotNull(device.findObject(By.text(label))).click()
            assertTrue("Desktop hint did not dismiss", device.wait(Until.gone(homeHint), 5_000))
        }
        capture("$prefix-desktop")
        requireNotNull(device.findObject(By.text(label))).click()
        awaitContent()
        assertFalse(device.hasObject(By.res(app.packageName, "guideGetStarted")))
        capture("$prefix-reopened-content")
    }

    private fun awaitContent() {
        await("Music content did not resume") { resumed().any { it is HostActivity } }
        assertFalse(device.hasObject(By.res(app.packageName, "guideGetStarted")))
    }

    private fun awaitSettings() {
        assertTrue("System default HOME settings missing", device.wait(
            Until.hasObject(By.res("android", "title").text(label)), 10_000))
    }

    private fun awaitView(id: String, timeout: Long = 10_000) {
        assertTrue("Missing $id", device.wait(Until.hasObject(By.res(app.packageName, id)), timeout))
    }

    private fun click(id: String) {
        awaitView(id)
        requireNotNull(device.findObject(By.res(app.packageName, id))).click()
    }

    private fun flow(paid: Boolean?, test: () -> Unit) {
        check(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1") { "Emulator only" }
        val originalHolders = homeHolders()
        val oldIdle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 500
        try {
            device.executeShellCommand("cmd role clear-role-holders --user 0 android.app.role.HOME")
            instrumentation.runOnMainSync {
                app.packageManager.clearPackagePreferredActivities(app.packageName)
                // null: no online config (even paid attribution must fall back to organic).
                val localConfig = app.resources.openRawResource(com.remax.launcherguide.R.raw.lguide_onboarding_config_default)
                    .bufferedReader().use { it.readText() }
                LauncherGuide.install(app, object : LauncherGuideHost by GlassLauncherGuideHost {
                    override fun isPaidUser() = paid != false
                    override fun openMainActivity() = GlassLauncherGuideHost.openGuideDestination(isPaidUser())
                    override fun getAttribution(timeoutMillis: Long, listener: (Boolean, Boolean) -> Unit): Boolean {
                        listener(true, paid != false)
                        return true
                    }
                    override fun cancelAttribution() = Unit
                    override fun isRemoteConfigReady() = true
                    override suspend fun getRemoteString(key: String): String? = when (key) {
                        "launcher_onboarding_config" -> if (paid == null) null else localConfig
                        "loading_max_wait_time" -> "1"
                        else -> null
                    }
                    override fun reportEvent(eventName: String, params: Map<String, Any>) = Unit
                })
            }
            test()
        } finally {
            instrumentation.runOnMainSync {
                val monitor = ActivityLifecycleMonitorRegistry.getInstance()
                listOf(Stage.RESUMED, Stage.STARTED, Stage.CREATED, Stage.STOPPED, Stage.PAUSED)
                    .flatMap { monitor.getActivitiesInStage(it).toList() }.distinct().forEach { it.finish() }
            }
            device.executeShellCommand("cmd role clear-role-holders --user 0 android.app.role.HOME")
            instrumentation.runOnMainSync {
                app.packageManager.clearPackagePreferredActivities(app.packageName)
                LauncherGuide.install(app, GlassLauncherGuideHost)
            }
            originalHolders.forEach {
                check(it.matches(Regex("[a-zA-Z0-9_.]+")))
                device.executeShellCommand("cmd role add-role-holder --user 0 android.app.role.HOME $it")
            }
            Configurator.getInstance().waitForIdleTimeout = oldIdle
            assertEquals("Restore HOME role", originalHolders, homeHolders())
        }
    }

    private fun homeHolders(): List<String> {
        val block = requireNotNull(Regex("name=android\\.app\\.role\\.HOME([^}]*)")
            .find(device.executeShellCommand("dumpsys role"))).groupValues[1]
        return Regex("holders=([^\\n]+)").find(block)?.groupValues?.get(1)?.trim()
            ?.split(Regex("[,\\s]+"))?.filter { it.isNotEmpty() } ?: emptyList()
    }

    private fun resumed(): List<Activity> {
        var result = emptyList<Activity>()
        instrumentation.runOnMainSync {
            result = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList()
        }
        return result
    }

    private fun await(message: String, timeout: Long = 10_000, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < until) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        fail(message)
    }

    private fun capture(name: String) {
        SystemClock.sleep(200)
        device.dumpWindowHierarchy(File(evidence, "$name.xml"))
        device.takeScreenshot(File(evidence, "$name.png"))
    }
}
