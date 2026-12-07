package com.amberwave.player.core.ads

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** All music placements go through this boundary and Remax bill. */
fun FragmentActivity.loadNative(
    container: ViewGroup,
    condition: () -> Boolean = { true },
    call: (Boolean) -> Unit = {},
    position: String? = null,
) {
    container.visibility = View.GONE
    val owner = container.findViewTreeLifecycleOwner()
    if (owner == null || position == null || !BusinessAds.available(position) || !condition()) {
        call(false)
        return
    }
    owner.lifecycleScope.launch {
        var shown = false
        try {
            owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (!isFinishing && !isDestroyed && condition()) {
                shown = BusinessAds.backend.native(this@loadNative, container, position) &&
                    owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                    BusinessAds.available(position) && condition()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // No fill and platform failures must never affect music content.
        } finally {
            container.visibility = if (shown) View.VISIBLE else View.GONE
            if (!shown) container.removeAllViews()
            call(shown)
        }
    }
}

enum class InterstitialPlacement(internal val switchKey: String) {
    HOME_RECOMMENDED_MORE_ENTRY(AdSwitchKey.HOME_RECOMMENDED_MORE_ENTRY_INTERSTITIAL),
    HOME_LOCAL_PLAYLISTS_ENTRY(AdSwitchKey.HOME_LOCAL_PLAYLISTS_ENTRY_INTERSTITIAL),
    HOME_FAVORITES_ENTRY(AdSwitchKey.HOME_FAVORITES_ENTRY_INTERSTITIAL),
    HOME_PLAYLIST_ENTRY(AdSwitchKey.HOME_PLAYLIST_ENTRY_INTERSTITIAL),
    ARTIST_LIST_NAME_ENTRY(AdSwitchKey.ARTIST_LIST_NAME_ENTRY_INTERSTITIAL),
    PLAYER_ARTIST_NAME_ENTRY(AdSwitchKey.PLAYER_ARTIST_NAME_ENTRY_INTERSTITIAL),
    SONG_INFO_ARTIST_ENTRY(AdSwitchKey.SONG_INFO_ARTIST_ENTRY_INTERSTITIAL),
}

private const val POST_NAVIGATION_PLACEMENT = "music.post_navigation_ad"

fun Bundle.requestPostNavigationInterstitial(placement: InterstitialPlacement): Bundle = apply {
    putString(POST_NAVIGATION_PLACEMENT, placement.name)
}

/** Called by the destination Fragment after its view exists; never delays navigation. */
fun Fragment.loadRequestedPostNavigationInterstitial(
    savedInstanceState: Bundle?,
    condition: () -> Boolean = { true },
    call: (Boolean) -> Unit = {},
) {
    val requested = arguments?.getString(POST_NAVIGATION_PLACEMENT)
    // Consume before scheduling: view recreation, rotation and saved-state restoration cannot replay it.
    arguments?.remove(POST_NAVIGATION_PLACEMENT)
    val placement = InterstitialPlacement.entries.firstOrNull { it.name == requested }
    if (savedInstanceState != null || placement == null) {
        call(false)
        return
    }
    val target = requireView()
    val owner = viewLifecycleOwner
    owner.lifecycleScope.launch {
        var shown = false
        try {
            owner.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            suspendCancellableCoroutine { continuation ->
                val listener = target.doOnPreDraw { if (continuation.isActive) continuation.resume(Unit) }
                continuation.invokeOnCancellation { listener.removeListener() }
                target.invalidate()
            }
            delay(350)
            val activity = activity ?: return@launch
            if (isResumed && owner.lifecycle.currentState == Lifecycle.State.RESUMED && condition() &&
                !activity.isFinishing && !activity.isDestroyed) {
                shown = BusinessAds.interstitial(activity, placement)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Failed/closed ads leave the user on this already-open destination.
        } finally {
            call(shown)
        }
    }
}
