package com.amberwave.player

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.amberwave.player.core.ads.AdSdkBootstrap
import com.amberwave.player.core.analytics.MusicTelemetry
import com.amberwave.player.glass.GlassSdk
import com.amberwave.player.integration.GlassLauncherGuideHost

/**
 * 应用唯一入口。
 *
 * 通过插件生成的 Glass 门面转发宿主生命周期和 Activity 启动。
 * 音乐业务广告通过 Remax core + bill；Launcher 内部初始化由 Glass 管理。
 */
class AmberPlayerApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AdSdkBootstrap.attachBaseContext()
    }

    override fun onCreate() {
        super.onCreate()
        GlassSdk.onCreate(this)
        MusicTelemetry.install()
        GlassSdk.setNetworkEventListener { info -> AdSdkBootstrap.onAttribution(info.organic) }
        GlassSdk.setErrorListener { error ->
            Log.w("MusicGlass", "SDK error ${error.code}: ${error.message}")
        }
        GlassLauncherGuideHost.install(this)
        GlassSdk.initialize { result ->
            if (result.success) {
                Log.i("MusicGlass", "Glass SDK initialized")
                GlassLauncherGuideHost.onSdkInitialized()
            } else {
                Log.e("MusicGlass", "Initialization failed ${result.code}: ${result.message}")
            }
        }

        // 本地凭据先兜底，Remote Config 完成后再热更新。
        CatalogGraph.initialize()
        RemoteConfigBootstrap.start()
        AdSdkBootstrap.initialize(this)
    }

    override fun startActivity(intent: Intent) {
        if (!GlassSdk.handleStartActivity(intent)) super.startActivity(intent)
    }

    override fun startActivity(intent: Intent, options: Bundle?) {
        if (!GlassSdk.handleStartActivity(intent, options)) super.startActivity(intent, options)
    }
}
