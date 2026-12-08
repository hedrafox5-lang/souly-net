package com.souly.net.background

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.webkit.*
import com.souly.net.core.AdBlockEngine
import com.souly.net.core.AutoConfirmJs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

abstract class BaseAccountWorkerService : Service() {

    private var webView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentHubUrl: String = "https://soulyp.fr-1.paas.massivegrid.net/hub"
    private var currentHubToken: String = ""
    private var currentAccountCode: String = "Account-1"
    private var autoConfirmEnabled: Boolean = true
    private var adBlockEnabled: Boolean = true

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val idleHibernateRunnable = Runnable {
        webView?.onPause()
        webView?.clearCache(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RUN_PROMPT) {
            val promptId = intent.getLongExtra(EXTRA_PROMPT_ID, 0L)
            val promptText = intent.getStringExtra(EXTRA_PROMPT_TEXT) ?: ""
            val targetUrl = intent.getStringExtra(EXTRA_TARGET_URL) ?: "https://gemini.google.com/app"
            currentAccountCode = intent.getStringExtra(EXTRA_ACCOUNT_CODE) ?: "Account-1"
            currentHubUrl = intent.getStringExtra(EXTRA_HUB_URL) ?: currentHubUrl
            currentHubToken = intent.getStringExtra(EXTRA_HUB_TOKEN) ?: currentHubToken
            autoConfirmEnabled = intent.getBooleanExtra(EXTRA_AUTO_CONFIRM, true)
            adBlockEnabled = intent.getBooleanExtra(EXTRA_AD_BLOCK, true)

            if (promptId > 0 && promptText.isNotBlank()) {
                mainHandler.removeCallbacks(idleHibernateRunnable)
                mainHandler.post {
                    executeInWebView(promptId, promptText, targetUrl)
                }
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let {
            it.onResume()
            return it
        }
        val wv = WebView(applicationContext)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = false
            blockNetworkImage = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(WorkerBridge(), "SoulyNetBridge")

        wv.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (autoConfirmEnabled && request != null) request.grant(request.resources)
                else super.onPermissionRequest(request)
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                if (autoConfirmEnabled && callback != null) callback.invoke(origin, true, false)
                else super.onGeolocationPermissionsShowPrompt(origin, callback)
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (autoConfirmEnabled && result != null) {
                    result.confirm()
                    return true
                }
                return super.onJsConfirm(view, url, message, result)
            }
        }

        webView = wv
        return wv
    }

    private fun executeInWebView(promptId: Long, promptText: String, targetUrl: String) {
        val wv = ensureWebView()
        var injected = false

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                if (adBlockEnabled && AdBlockEngine.shouldBlock(request?.url?.toString())) {
                    return AdBlockEngine.emptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (autoConfirmEnabled) {
                    view?.evaluateJavascript(AutoConfirmJs.AUTO_CONFIRM_SCRIPT, null)
                }
                if (!injected) {
                    injected = true
                    mainHandler.postDelayed({
                        view?.evaluateJavascript(
                            AutoConfirmJs.buildPromptRunnerScript(promptId, promptText),
                            null
                        )
                    }, 1200L)
                }
            }
        }

        val current = wv.url ?: ""
        if (current.startsWith(targetUrl)) {
            if (autoConfirmEnabled) wv.evaluateJavascript(AutoConfirmJs.AUTO_CONFIRM_SCRIPT, null)
            wv.evaluateJavascript(AutoConfirmJs.buildPromptRunnerScript(promptId, promptText), null)
        } else {
            wv.loadUrl(targetUrl)
        }
    }

    inner class WorkerBridge {
        @JavascriptInterface
        fun onPromptResult(promptId: Long, ok: Boolean, responseText: String, errorMsg: String) {
            Thread {
                postPromptResponse(promptId, ok, responseText, errorMsg)
            }.start()
            mainHandler.postDelayed(idleHibernateRunnable, 30_000L)
        }

        @JavascriptInterface
        fun onAutoConfirmed(buttonLabel: String, pageUrl: String) {
            Thread {
                postAutoConfirmLog(buttonLabel, pageUrl)
            }.start()
        }
    }

    private fun postPromptResponse(promptId: Long, ok: Boolean, responseText: String, errorMsg: String) {
        if (currentHubToken.isBlank()) return
        val payload = JSONObject().apply {
            put("status", if (ok) "done" else "failed")
            put("account_code", currentAccountCode)
            put("response_text", responseText)
            put("error_message", errorMsg)
        }
        val req = Request.Builder()
            .url("$currentHubUrl/api/v1/soulynet/prompts/$promptId/response")
            .addHeader("Authorization", "Bearer $currentHubToken")
            .addHeader("Accept", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        runCatching { http.newCall(req).execute().close() }
    }

    private fun postAutoConfirmLog(buttonLabel: String, pageUrl: String) {
        if (currentHubToken.isBlank()) return
        val payload = JSONObject().apply {
            put("account_code", currentAccountCode)
            put("action_label", buttonLabel)
            put("page_url", pageUrl)
        }
        val req = Request.Builder()
            .url("$currentHubUrl/api/v1/soulynet/auto-confirm-logs")
            .addHeader("Authorization", "Bearer $currentHubToken")
            .addHeader("Accept", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        runCatching { http.newCall(req).execute().close() }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_RUN_PROMPT = "com.souly.net.ACTION_RUN_PROMPT"
        const val EXTRA_PROMPT_ID = "prompt_id"
        const val EXTRA_ACCOUNT_CODE = "account_code"
        const val EXTRA_PROMPT_TEXT = "prompt_text"
        const val EXTRA_TARGET_URL = "target_url"
        const val EXTRA_HUB_URL = "hub_url"
        const val EXTRA_HUB_TOKEN = "hub_token"
        const val EXTRA_AUTO_CONFIRM = "auto_confirm"
        const val EXTRA_AD_BLOCK = "ad_block"
    }
}
