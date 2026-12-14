package com.vakrokti.kdpwidget

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class KdpLoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var tvStatus: TextView
    private var extracted = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_kdp_login)

        webView = findViewById(R.id.webview_kdp)
        tvStatus = findViewById(R.id.tv_login_status)

        findViewById<Button>(R.id.btn_login_close).setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.btn_login_extract).setOnClickListener {
            tvStatus.text = "Reading Today, Yesterday and This month..."
            webView.evaluateJavascript(KdpExtractorJs.NETWORK_HOOK_SCRIPT, null)
            webView.evaluateJavascript("window.__vakroktiRunning = false;", null)
            webView.evaluateJavascript(KdpExtractorJs.SCRIPT, null)
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            userAgentString = KdpExtractorJs.DESKTOP_LIKE_UA
        }
        webView.clearCache(true)

        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun onMetricsExtracted(json: String) {
                cookieManager.flush()
                val parsed = KdpStore.parseExtractedJson(json)
                runOnUiThread {
                    if (parsed != null && !extracted) {
                        extracted = true
                        KdpStore.save(this@KdpLoginActivity, parsed)
                        KdpWidgetProvider.updateAllWidgets(this@KdpLoginActivity)
                        tvStatus.text = "Synced. Returning..."
                        finish()
                    } else {
                        tvStatus.text = "Dashboard loaded. Tap Capture now to retry."
                    }
                }
            }

            @JavascriptInterface
            fun onAuthRequired() {
                runOnUiThread {
                    tvStatus.text = "Sign in to Amazon KDP below"
                }
            }

            @JavascriptInterface
            fun onError(msg: String) {
                runOnUiThread {
                    tvStatus.text = "Waiting on KDP dashboard ($msg)"
                }
            }
        }, "KdpBridge")

        webView.webViewClient = object : WebViewClient() {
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
                if (lower.contains("kdpreports.amazon.com") &&
                    !lower.contains("/ap/signin") &&
                    !lower.contains("/ap/mfa")
                ) {
                    tvStatus.text = "Signed in. Reading KDP tabs..."
                    view?.evaluateJavascript(KdpExtractorJs.NETWORK_HOOK_SCRIPT, null)
                    view?.evaluateJavascript(KdpExtractorJs.SCRIPT, null)
                }
            }
        }

        webView.loadUrl(KdpExtractorJs.DASHBOARD_URL)
    }

    override fun onDestroy() {
        try {
            webView.removeJavascriptInterface("KdpBridge")
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
