package com.amberwave.player.core.analytics

import android.util.Log
import com.amberwave.player.BuildConfig
import com.amberwave.player.glass.GlassSdk
import net.corekit.core.report.ReportDataManager
import net.corekit.core.report.ReporterData
import org.json.JSONObject

/** Remax's reporting contract, delivered through the already initialized Glass analytics stack. */
internal object MusicTelemetry {
    fun install() = ReportDataManager.setReporters(listOf(GlassBusinessReporter))
}

internal object GlassBusinessReporter : ReporterData {
    override fun getName() = "music_glass"

    override fun reportData(eventName: String, data: Map<String, Any>) {
        GlassSdk.trackEvent(eventName, data)
        if (BuildConfig.DEBUG && eventName.startsWith("music_")) {
            Log.d("MusicEvents", JSONObject().put("event", eventName).put("params", JSONObject(data)).toString())
        }
    }

    override fun setCommonParams(params: Map<String, Any>) = GlassSdk.setAnalyticsSuperProperties(params)
    override fun setUserParams(params: Map<String, Any>) = GlassSdk.setAnalyticsUserProperties(params)
}
