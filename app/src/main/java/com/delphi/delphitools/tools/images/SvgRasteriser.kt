package com.delphi.delphitools.tools.images

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

/** dt-ios SVGMaskRasteriser and SVGPreviewView: an SVG drawn as a file renders, an `<img>` in an offscreen WebView with scripts off. */
object SvgRasteriser {
    private const val TIMEOUT_MS = 5_000L
    private const val STRIP = 512

    /** [svg] contained in a transparent [width] by [height] picture, or null when it does not load; main thread only. */
    suspend fun draw(context: Context, svg: String, width: Int, height: Int): Bitmap? = withTimeoutOrNull(TIMEOUT_MS) {
        val image = ImageFiles.unlessOutOfMemory { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) } ?: return@withTimeoutOrNull null
        val loaded = CompletableDeferred<Boolean>()
        val painted = CompletableDeferred<Unit>()
        val web = WebView(context)
        try {
            web.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            web.setBackgroundColor(Color.TRANSPARENT)
            web.settings.javaScriptEnabled = false
            web.settings.blockNetworkLoads = true
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    loaded.complete(true)
                }

                // default kills the app
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    loaded.complete(false)
                    painted.complete(Unit)
                    return true
                }
            }
            web.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            web.layout(0, 0, width, height)
            web.loadDataWithBaseURL(null, SvgMarkup.imagePage(svg, "transparent"), "text/html", "utf-8", null)
            if (!loaded.await()) return@withTimeoutOrNull null
            web.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    painted.complete(Unit)
                }
            })
            painted.await()
            val canvas = Canvas(image)
            for (top in 0 until height step STRIP) {
                canvas.save()
                canvas.clipRect(0, top, width, minOf(height, top + STRIP))
                web.draw(canvas)
                canvas.restore()
                yield()
            }
            image
        } finally {
            web.destroy()
        }
    }
}
