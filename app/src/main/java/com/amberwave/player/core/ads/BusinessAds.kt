package com.amberwave.player.core.ads

import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import com.android.common.bill.ads.AdResult
import com.android.common.bill.ads.PreloadController
import com.android.common.bill.ads.bidding.AdCacheStatusController
import com.android.common.bill.ads.config.AdType
import com.android.common.bill.ads.ext.AdShowExt
import com.amberwave.player.glass.GlassSdk
import net.corekit.core.controller.AdSlotSwitchController
import net.corekit.core.controller.ChannelUserController

internal interface BusinessAdBackend {
    suspend fun native(activity: FragmentActivity, container: ViewGroup, position: String): Boolean
    fun interstitialReady(): Boolean
    fun preloadInterstitial(activity: FragmentActivity) = Unit
    suspend fun interstitial(activity: FragmentActivity, position: String): Boolean
}

internal object RemaxBillBackend : BusinessAdBackend {
    override suspend fun native(activity: FragmentActivity, container: ViewGroup, position: String) =
        AdShowExt.showNativeAdInContainer(activity, container, position = position)

    override fun interstitialReady(): Boolean =
        !AdShowExt.isAnyInterstitialOrFullScreenNativeShowing() &&
            AdCacheStatusController.getPlatformCacheStatuses(AdType.INTERSTITIAL).any { it.hasCache }

    override fun preloadInterstitial(activity: FragmentActivity) {
        val context = activity.applicationContext
        PreloadController.preloadAdmobInterstitial(context)
        PreloadController.preloadGamInterstitial(context)
        PreloadController.preloadPangleInterstitial(context)
        PreloadController.preloadTopOnInterstitial(context)
    }

    override suspend fun interstitial(activity: FragmentActivity, position: String): Boolean {
        // Glass appShowAd is the host's before-show notification (2 = interstitial).
        // It keeps a fullscreen ad in the correct task when this app is the default HOME.
        GlassSdk.appShowAd(activity, position, 2)
        return AdShowExt.showInterstitialAd(activity, ignoreFullNative = true, position = position) is AdResult.Success
    }
}

internal object BusinessAds {
    // Injectable boundaries allow androidTest to exercise lifecycle/no-fill without live ad clicks.
    internal var backend: BusinessAdBackend = RemaxBillBackend
    internal var slotEnabled: (String) -> Boolean = AdSlotSwitchController::isEnabled
    private var fullscreen = false

    val nativePositions = setOf(
        AdSwitchKey.HOME_BOTTOM_NATIVE, AdSwitchKey.SEARCH_RESULT_BOTTOM_NATIVE,
        AdSwitchKey.RECOMMENDED_MUSIC_BOTTOM_NATIVE, AdSwitchKey.LOCAL_MUSIC_BOTTOM_NATIVE,
        AdSwitchKey.ARTIST_DETAIL_BOTTOM_NATIVE, AdSwitchKey.PLAYLIST_DETAIL_BOTTOM_NATIVE,
        AdSwitchKey.FAVORITES_BOTTOM_NATIVE, AdSwitchKey.SETTINGS_BOTTOM_NATIVE,
    )
    val positions = nativePositions + InterstitialPlacement.entries.map { it.switchKey }
    val paidOnlyPositions = setOf(
        AdSwitchKey.SETTINGS_BOTTOM_NATIVE,
        AdSwitchKey.HOME_LOCAL_PLAYLISTS_ENTRY_INTERSTITIAL,
        AdSwitchKey.HOME_FAVORITES_ENTRY_INTERSTITIAL,
        AdSwitchKey.ARTIST_LIST_NAME_ENTRY_INTERSTITIAL,
        AdSwitchKey.PLAYER_ARTIST_NAME_ENTRY_INTERSTITIAL,
        AdSwitchKey.SONG_INFO_ARTIST_ENTRY_INTERSTITIAL,
    )

    fun available(position: String): Boolean = runCatching {
        position in positions &&
            (position !in paidOnlyPositions || ChannelUserController.isPaidChannel()) &&
            slotEnabled(position)
    }.getOrDefault(false)

    suspend fun interstitial(activity: FragmentActivity, placement: InterstitialPlacement): Boolean {
        if (fullscreen || !available(placement.switchKey)) return false
        if (!backend.interstitialReady()) {
            // Stay on the destination; inventory can serve the next eligible navigation.
            // Business code adds no startup delay or cooldown to SDK requests.
            backend.preloadInterstitial(activity)
            return false
        }
        fullscreen = true
        return try {
            backend.interstitial(activity, placement.switchKey)
        } finally {
            // Release the in-flight guard after success, failure or cancellation.
            fullscreen = false
        }
    }
}
