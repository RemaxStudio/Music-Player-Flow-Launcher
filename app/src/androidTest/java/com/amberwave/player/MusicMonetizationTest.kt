package com.amberwave.player

import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.amberwave.player.core.ads.*
import com.amberwave.player.core.analytics.EventTracker
import com.amberwave.player.core.analytics.MusicTelemetry
import com.amberwave.catalog.model.CatalogPlatform
import com.android.common.bill.BillConfig
import kotlinx.coroutines.runBlocking
import net.corekit.core.controller.AdSlotSwitchController
import net.corekit.core.controller.ChannelUserController
import net.corekit.core.report.ReportDataManager
import net.corekit.core.report.ReporterData
import net.corekit.core.utils.ConfigRemoteManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** All simulated creatives/attribution live in androidTest; production always uses Remax bill. */
@RunWith(AndroidJUnit4::class)
class MusicMonetizationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test fun allFifteenSlotsUseCoreAndSixSlotsRemainPaidOnly() = isolated {
        setConfig(1, 1)
        AdSdkBootstrap.onAttribution(false)
        assertEquals(15, BusinessAds.positions.size)
        BusinessAds.positions.forEach { assertTrue(it, BusinessAds.available(it)) }
        AdSdkBootstrap.onAttribution(true)
        assertEquals(6, BusinessAds.paidOnlyPositions.size)
        BusinessAds.positions.forEach { assertEquals(it, it !in BusinessAds.paidOnlyPositions, BusinessAds.available(it)) }
        AdSdkBootstrap.onAttribution(false)
        BusinessAds.positions.forEach { disabled ->
            val paid = JSONObject().apply { BusinessAds.positions.forEach { put(it, if (it == disabled) 0 else 1) } }
            assertTrue(AdSlotSwitchController.updateConfig(JSONObject().put("paid", paid).put("organic", paid).toString()))
            BusinessAds.positions.forEach { assertEquals(it, it != disabled, BusinessAds.available(it)) }
        }
        AdSlotSwitchController.clearConfig()
        BusinessAds.positions.forEach { assertFalse(it, BusinessAds.available(it)) }
        assertFalse(BusinessAds.available("SettingsFragment"))
    }

    @Test fun nativeNoFillAndFailureLeaveNoBlankAndSuccessLiftsMiniPlayer() = isolated {
        setConfig(1, 1)
        AdSdkBootstrap.onAttribution(false)
        val backend = RecordingBackend()
        BusinessAds.backend = backend
        ActivityScenario.launch(HostActivity::class.java).use { scenario ->
            val fragment = AdHarnessFragment()
            scenario.onActivity { mountHarness(it, fragment) }
            waitFor("harness resumed") { fragment.isResumed }
            scenario.onActivity {
                fragment.requestNative()
            }
            waitFor("no-fill callback") { fragment.nativeResults.size == 1 }
            scenario.onActivity {
                assertEquals(View.GONE, fragment.ad.visibility)
                assertEquals(0, fragment.ad.childCount)
                backend.throwNative = true
                fragment.requestNative()
            }
            waitFor("failure callback") { fragment.nativeResults.size == 2 }
            scenario.onActivity {
                assertFalse(fragment.nativeResults.last())
                assertEquals(View.GONE, fragment.ad.visibility)
                backend.throwNative = false
                backend.nativeSuccess = true
                val slot = BottomAdSlot(it, fragment.ad, fragment.content, 8, fragment.mini)
                fragment.slot = slot
                slot.setMiniPlayerVisible(true)
                slot.loadOnce(position = AdSwitchKey.HOME_BOTTOM_NATIVE)
                slot.loadOnce(position = AdSwitchKey.HOME_BOTTOM_NATIVE)
            }
            waitFor("native fill") { backend.nativeCalls.count { it == AdSwitchKey.HOME_BOTTOM_NATIVE } == 3 && fragment.ad.visibility == View.VISIBLE }
            scenario.onActivity {
                val dp = it.resources.displayMetrics.density
                assertEquals(((60 + 12) * dp).toInt(), (fragment.mini.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin)
                assertEquals(((8 + 60 + 72 + 12) * dp).toInt(), fragment.content.paddingBottom)
                fragment.slot!!.setSuppressed(true)
                assertEquals(View.GONE, fragment.ad.visibility)
                assertEquals(((8 + 72 + 12) * dp).toInt(), fragment.content.paddingBottom)
                fragment.slot!!.setSuppressed(false)
                assertEquals(View.VISIBLE, fragment.ad.visibility)
                assertEquals(3, backend.nativeCalls.size)
            }
        }
    }

    @Test fun postNavigationWaitsForFrameAndResumedAndNeverReplaysAfterRecreation() = isolated {
        setConfig(1, 1)
        AdSdkBootstrap.onAttribution(false)
        val backend = RecordingBackend()
        BusinessAds.backend = backend
        // Core parsing is tested separately; a cold-start remote refresh must not change this timing fixture.
        BusinessAds.slotEnabled = { it == AdSwitchKey.HOME_RECOMMENDED_MORE_ENTRY_INTERSTITIAL }
        ActivityScenario.launch(HostActivity::class.java).use { scenario ->
            fun enter(): AdHarnessFragment {
                val fragment = AdHarnessFragment().apply {
                    arguments = Bundle().requestPostNavigationInterstitial(InterstitialPlacement.HOME_RECOMMENDED_MORE_ENTRY)
                }
                scenario.onActivity { mountHarness(it, fragment) }
                waitFor("ad completion") { fragment.interstitialFinished }
                return fragment
            }
            val shown = enter()
            assertEquals(listOf(AdSwitchKey.HOME_RECOMMENDED_MORE_ENTRY_INTERSTITIAL), backend.interstitialCalls)
            assertTrue("350ms after destination's first frame", backend.shownAt - shown.firstFrameAt >= 350)
            assertTrue(backend.resumedAtShow)
            scenario.recreate()
            SystemClock.sleep(700)
            assertEquals("Recreation cannot replay consumed intent", 1, backend.interstitialCalls.size)
            enter()
            assertEquals("Next navigation has no business cooldown", 2, backend.interstitialCalls.size)
            backend.throwInterstitial = true
            enter()
            assertEquals(3, backend.interstitialCalls.size)
            backend.throwInterstitial = false
            enter()
            assertEquals("Failed requests do not block the next navigation", 4, backend.interstitialCalls.size)
            backend.ready = false
            enter()
            assertEquals("No cache never blocks navigation", 4, backend.interstitialCalls.size)
            assertEquals("Eligible empty inventory starts a preload", 1, backend.preloads)
            enter()
            assertEquals("No business cooldown on preload requests", 2, backend.preloads)
            backend.ready = true
            enter()
            assertEquals("Ready cache can serve the next navigation immediately", 5, backend.interstitialCalls.size)
        }
    }

    @Test fun leavingTargetBeforeDelayCancelsInterstitial() = isolated {
        setConfig(1, 1)
        AdSdkBootstrap.onAttribution(false)
        val backend = RecordingBackend()
        BusinessAds.backend = backend
        BusinessAds.slotEnabled = { it == AdSwitchKey.HOME_RECOMMENDED_MORE_ENTRY_INTERSTITIAL }
        ActivityScenario.launch(HostActivity::class.java).use { scenario ->
            scenario.onActivity {
                val fragment = AdHarnessFragment().apply {
                    arguments = Bundle().requestPostNavigationInterstitial(InterstitialPlacement.HOME_RECOMMENDED_MORE_ENTRY)
                }
                mountHarness(it, fragment)
                mountHarness(it, AdHarnessFragment())
            }
            SystemClock.sleep(800)
            assertTrue(backend.interstitialCalls.isEmpty())
        }
    }

    @Test fun allNineMusicEventFamiliesDispatchSafeParametersThroughCore() = isolated {
        val events = CopyOnWriteArrayList<Pair<String, Map<String, Any>>>()
        ReportDataManager.setReporters(listOf(object : ReporterData {
            override fun getName() = "music_contract_test"
            override fun reportData(eventName: String, data: Map<String, Any>) { events += eventName to data }
            override fun setCommonParams(params: Map<String, Any>) = Unit
            override fun setUserParams(params: Map<String, Any>) = Unit
        }))
        EventTracker.screenView(EventTracker.Screen.HOME)
        EventTracker.trackSelected(EventTracker.Surface.LOCAL_MUSIC, null, 100)
        EventTracker.playback(EventTracker.PlaybackAction.SEEK, EventTracker.Surface.PLAYER)
        EventTracker.playbackError(CatalogPlatform.AUDIUS, 2004)
        EventTracker.search(EventTracker.SearchAction.SUCCESS, 8, 20)
        EventTracker.trackAction(EventTracker.TrackAction.DOWNLOAD, EventTracker.Surface.TRACK_ACTION_SHEET, CatalogPlatform.JAMENDO, EventTracker.Outcome.SUCCESS)
        EventTracker.playlist(EventTracker.PlaylistAction.CREATE, EventTracker.Outcome.SUCCESS)
        EventTracker.settings(EventTracker.SettingsAction.APPLY_LANGUAGE, EventTracker.Outcome.SUCCESS, "de")
        EventTracker.localMediaPermission(EventTracker.Outcome.DENIED)
        assertEquals(9, events.map { it.first }.distinct().size)
        assertEquals("local_or_unknown", events.first { it.first == "music_track_select" }.second["platform"])
        assertEquals(2004, events.first { it.first == "music_playback_error" }.second["error_code"])
        events.forEach { (_, params) ->
            assertTrue(params.keys.none { it in setOf("query", "title", "artist", "url", "playlist_name", "error_message", "api_key") })
        }
        ReportDataManager.setReporters(listOf(object : ReporterData {
            override fun getName() = "throwing_test"
            override fun reportData(eventName: String, data: Map<String, Any>) { error("transport failed") }
            override fun setCommonParams(params: Map<String, Any>) = Unit
            override fun setUserParams(params: Map<String, Any>) = Unit
        }))
        EventTracker.screenView(EventTracker.Screen.SETTINGS) // Must never throw into the page.
    }

    @Test fun realBillHasRenderersAndRealTelemetryIsInstalled() = isolated {
        instrumentation.waitForIdleSync()
        assertNotNull(BillConfig.admob)
        assertNotNull(BillConfig.admobNativeRenderer)
        assertNotNull(BillConfig.gamNativeRenderer)
        assertNotNull(BillConfig.pangleNativeRenderer)
        assertNotNull(BillConfig.toponNativeRenderer)
        assertNotNull(BillConfig.adLoadingDialogRenderer)
        assertSame(RemaxBillBackend, BusinessAds.backend)
        MusicTelemetry.install()
        assertTrue(ReportDataManager.isInitialized())
        EventTracker.screenView(EventTracker.Screen.SETTINGS)
        val remote = runBlocking { ConfigRemoteManager.getString("ad_slot_switch", "").orEmpty() }
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\ncore=1.0.15 bill=1.0.60; remotePresent=${remote.isNotBlank()}; enabled=${BusinessAds.positions.filter(BusinessAds::available)}\n") })
    }

    @Test fun realBillNativeRequestDoesNotBlockMusicDestination() = isolated {
        setConfig(1, 1)
        AdSdkBootstrap.onAttribution(false)
        BusinessAds.backend = RemaxBillBackend
        val fragment = AdHarnessFragment()
        ActivityScenario.launch(HostActivity::class.java).use { scenario ->
            scenario.onActivity { mountHarness(it, fragment) }
            waitFor("real native destination") { fragment.isResumed }
            scenario.onActivity { fragment.requestNative() }
            val end = SystemClock.uptimeMillis() + 20_000
            while (fragment.nativeResults.isEmpty() && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
            scenario.onActivity {
                assertTrue(fragment.isResumed)
                assertEquals("Music destination", fragment.content.text.toString())
                if (fragment.nativeResults.lastOrNull() == false) assertEquals(View.GONE, fragment.ad.visibility)
            }
            instrumentation.sendStatus(0, Bundle().apply {
                putString("stream", "\nReal bill native request: result=${fragment.nativeResults.lastOrNull() ?: "pending; cancelled on leaving"}; destination remains usable\n")
            })
        }
    }

    private fun setConfig(paidValue: Int, organicValue: Int) {
        val paid = JSONObject(); val organic = JSONObject()
        BusinessAds.positions.forEach { paid.put(it, paidValue); organic.put(it, organicValue) }
        assertTrue(AdSlotSwitchController.updateConfig(JSONObject().put("paid", paid).put("organic", organic).toString()))
    }

    private fun isolated(test: () -> Unit) {
        check(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val original = runBlocking { ConfigRemoteManager.getString("ad_slot_switch", "").orEmpty() }
        val channel = ChannelUserController.getCurrentChannel()
        val backend = BusinessAds.backend
        val enabled = BusinessAds.slotEnabled
        try { test() } finally {
            BusinessAds.backend = backend
            BusinessAds.slotEnabled = enabled
            AdSlotSwitchController.clearConfig()
            if (original.isNotBlank()) AdSlotSwitchController.updateConfig(original)
            ChannelUserController.forceSetChannel(channel)
            MusicTelemetry.install()
        }
    }

    private fun waitFor(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }
}

class AdHarnessFragment : Fragment() {
    lateinit var ad: FrameLayout
    lateinit var content: TextView
    lateinit var mini: FrameLayout
    var slot: BottomAdSlot? = null
    val nativeResults = CopyOnWriteArrayList<Boolean>()
    @Volatile var interstitialFinished = false
    @Volatile var firstFrameAt = 0L
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        FrameLayout(requireContext()).apply {
            content = TextView(context).apply { text = "Music destination" }
            mini = FrameLayout(context)
            ad = FrameLayout(context)
            addView(content); addView(mini); addView(ad)
        }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.doOnPreDraw { firstFrameAt = SystemClock.uptimeMillis() }
        loadRequestedPostNavigationInterstitial(savedInstanceState, call = { interstitialFinished = true })
    }
    fun requestNative() = requireActivity().loadNative(ad, position = AdSwitchKey.HOME_BOTTOM_NATIVE, call = { nativeResults += it })
}

private class RecordingBackend : BusinessAdBackend {
    val nativeCalls = CopyOnWriteArrayList<String>()
    val interstitialCalls = CopyOnWriteArrayList<String>()
    var nativeSuccess = false
    var throwNative = false
    var throwInterstitial = false
    var ready = true
    var preloads = 0
    var resumedAtShow = false
    var shownAt = 0L
    override suspend fun native(activity: FragmentActivity, container: ViewGroup, position: String): Boolean {
        nativeCalls += position
        if (throwNative) error("no network")
        if (nativeSuccess) container.addView(TextView(activity).apply { text = "TEST AD" })
        return nativeSuccess
    }
    override fun interstitialReady() = ready
    override fun preloadInterstitial(activity: FragmentActivity) { preloads++ }
    override suspend fun interstitial(activity: FragmentActivity, position: String): Boolean {
        shownAt = SystemClock.uptimeMillis()
        resumedAtShow = activity.lifecycle.currentState == Lifecycle.State.RESUMED
        interstitialCalls += position
        if (throwInterstitial) error("show failed")
        return true
    }
}

private fun mountHarness(activity: FragmentActivity, fragment: Fragment) {
    activity.supportFragmentManager.beginTransaction().apply {
        activity.supportFragmentManager.fragments.forEach { remove(it) }
        add(android.R.id.content, fragment)
    }.commitNow()
}
