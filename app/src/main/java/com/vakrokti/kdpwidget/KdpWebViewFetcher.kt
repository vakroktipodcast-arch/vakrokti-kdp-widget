package com.vakrokti.kdpwidget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed class FetchResult {
    data class Success(val snapshot: KdpSnapshot) : FetchResult()
    data object AuthRequired : FetchResult()
    data class Failure(val reason: String) : FetchResult()
}

object KdpWebViewFetcher {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetch(context: Context, timeoutMs: Long = 45_000L): FetchResult {
        val result = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) {
                fetchOnMain(context.applicationContext)
            }
        }
        return result ?: FetchResult.Failure("Sync timed out")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchOnMain(appContext: Context): FetchResult =
        suspendCancellableCoroutine { cont ->
            var webView: WebView? = null
            var finished = false

            fun finish(result: FetchResult) {
                if (finished) return
                finished = true
                webView?.post {
                    try {
                        webView?.stopLoading()
                        webView?.removeJavascriptInterface("KdpBridge")
                        webView?.destroy()
                    } catch (_: Exception) {
                    }
                    webView = null
                }
                if (cont.isActive) cont.resume(result)
            }

            try {
                val wv = WebView(appContext)
                webView = wv

                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(wv, true)

                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    userAgentString = KdpExtractorJs.DESKTOP_LIKE_UA
                }

                // Clear cached API/HTML responses so Refresh always fetches live KDP data
                wv.clearCache(true)

                val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
                val heightSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                wv.measure(widthSpec, heightSpec)
                wv.layout(0, 0, 1080, 1920)

                wv.addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onMetricsExtracted(json: String) {
                        cookieManager.flush()
                        val parsed = KdpStore.parseExtractedJson(json)
                        if (parsed != null) {
                            finish(FetchResult.Success(parsed))
                        } else {
                            finish(FetchResult.Failure("Could not read KDP numbers"))
                        }
                    }

                    @JavascriptInterface
                    fun onAuthRequired() {
                        finish(FetchResult.AuthRequired)
                    }

                    @JavascriptInterface
                    fun onError(msg: String) {
                        finish(FetchResult.Failure(msg))
                    }
                }, "KdpBridge")

                wv.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        val lower = (url ?: "").lowercase()
                        if (lower.contains("kdpreports.amazon.com")) {
                            view?.evaluateJavascript(KdpExtractorJs.NETWORK_HOOK_SCRIPT, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        val lower = (url ?: "").lowercase()
                        if (lower.contains("/ap/signin") ||
                            lower.contains("/ap/mfa") ||
                            lower.contains("/ap/cvf")
                        ) {
                            finish(FetchResult.AuthRequired)
                            return
                        }
                        if (lower.contains("kdpreports.amazon.com")) {
                            view?.evaluateJavascript(KdpExtractorJs.NETWORK_HOOK_SCRIPT, null)
                            view?.evaluateJavascript(KdpExtractorJs.SCRIPT, null)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            finish(FetchResult.Failure("Network error while reaching KDP"))
                        }
                    }
                }

                cont.invokeOnCancellation {
                    finished = true
                    wv.post {
                        try {
                            wv.stopLoading()
                            wv.removeJavascriptInterface("KdpBridge")
                            wv.destroy()
                        } catch (_: Exception) {
                        }
                    }
                }

                wv.loadUrl(KdpExtractorJs.DASHBOARD_URL)
            } catch (e: Exception) {
                finish(FetchResult.Failure(e.message ?: "WebView init error"))
            }
        }
}
