package com.amberwave.player.core.ads

import android.app.Application
import com.android.common.bill.ads.log.AdLogger
import com.amberwave.player.BuildConfig
import com.amberwave.player.integration.ad.LcbAdInitializer
import net.corekit.core.controller.ChannelUserController
import net.corekit.core.log.CoreLogger

object AdSdkBootstrap {
    /** Runs before Core's ContentProvider; unknown attribution must not imply a paid user. */
    fun attachBaseContext() {
        CoreLogger.setLogEnabled(BuildConfig.DEBUG)
        AdLogger.setLogEnabled(BuildConfig.DEBUG)
        ChannelUserController.setDefaultChannel("natural")
    }

    fun onAttribution(organic: Boolean) {
        ChannelUserController.forceSetChannel(
            if (organic) ChannelUserController.UserChannelType.NATURAL
            else ChannelUserController.UserChannelType.PAID,
        )
    }

    fun initialize(application: Application) = LcbAdInitializer.initialize(application)
}
