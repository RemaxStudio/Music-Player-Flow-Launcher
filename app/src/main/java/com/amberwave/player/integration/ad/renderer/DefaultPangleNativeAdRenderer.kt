package com.amberwave.player.integration.ad.renderer

import android.content.Context
import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.android.common.bill.ads.renderer.PangleNativeAdRenderer
import com.android.common.bill.ui.pangle.PangleNativeAdStyle
import com.bytedance.sdk.openadsdk.api.nativeAd.PAGNativeAdData
import com.bytedance.sdk.openadsdk.api.nativeAd.PAGViewBinder
import com.amberwave.player.R
import java.net.HttpURLConnection
import java.net.URL

class DefaultPangleNativeAdRenderer : PangleNativeAdRenderer {

    override fun createLayout(context: Context, style: PangleNativeAdStyle): ViewGroup {
        return LayoutInflater.from(context)
            .inflate(R.layout.layout_native_ad_pangle, null, false) as ViewGroup
    }

    override fun bindData(context: Context, adView: ViewGroup, nativeAdData: PAGNativeAdData) {
        val ivIcon = adView.findViewById<ImageView>(R.id.iv_ad_icon)
        val tvTitle = adView.findViewById<TextView>(R.id.tv_ad_title)
        val tvDesc = adView.findViewById<TextView>(R.id.tv_ad_description)
        val tvButton = adView.findViewById<TextView>(R.id.tv_ad_button)

        tvTitle.text = nativeAdData.title
        tvDesc.text = nativeAdData.description
        tvButton.text = nativeAdData.buttonText

        nativeAdData.icon?.imageUrl?.let { url ->
            loadImageInto(url, ivIcon)
        }
    }

    override fun createViewBinder(container: ViewGroup, adView: ViewGroup): PAGViewBinder {
        return PAGViewBinder.Builder(container).build()
    }

    override fun getClickViews(adView: ViewGroup): List<View> {
        return listOf(
            adView.findViewById(R.id.tv_ad_button),
            adView.findViewById(R.id.tv_ad_title),
            adView.findViewById(R.id.iv_ad_icon)
        )
    }

    private fun loadImageInto(url: String, imageView: ImageView) {
        Thread {
            runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.doInput = true
                connection.connect()
                val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                imageView.post { imageView.setImageBitmap(bitmap) }
            }
        }.start()
    }
}
