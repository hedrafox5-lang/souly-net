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
import com.souly.net.core.SoulyNetConfig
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
    private var currentPromptId: Long = 0L
    private var autoConfirmEnabled: Boolean = true
    private var adBlockEnabled: Boolean = true
    private var isLockedAccount: Boolean = false
    private var safetyTimeoutRunnable: Runnable? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val idleShutdownRunnable = Runnable {
        if (!isLockedAccount) {
            releaseWebViewAndStop()
        } else {
            webView?.onPause()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RUN_PROMPT) {
            val promptId = intent.getLongExtra(EXTRA_PROMPT_ID, 0L)
            val promptText = intent.getStringExtra(EXTRA_PROMPT_TEXT) ?: ""
            val accountCode = intent.getStringExtra(EXTRA_ACCOUNT_CODE) ?: "Account-1"
            val config = SoulyNetConfig(this)
            val savedUrl = config.getAccountUrl(accountCode)
            val targetUrl = intent.getStringExtra(EXTRA_TARGET_URL)
                ?.takeIf { it.isNotBlank() } ?: savedUrl

            currentAccountCode = accountCode
            currentPromptId = promptId
            currentHubUrl = intent.getStringExtra(EXTRA_HUB_URL) ?: currentHubUrl
            currentHubToken = intent.getStringExtra(EXTRA_HUB_TOKEN) ?: currentHubToken
            autoConfirmEnabled = intent.getBooleanExtra(EXTRA_AUTO_CONFIRM, true)
            adBlockEnabled = intent.getBooleanExtra(EXTRA_AD_BLOCK, true)
            isLockedAccount = intent.getBooleanExtra(EXTRA_KEEP_ALIVE_LOCK, false)

            config.saveAccountUrl(accountCode, targetUrl)

            if (promptId > 0 && promptText.isNotBlank()) {
                mainHandler.removeCallbacks(idleShutdownRunnable)
                scheduleSafetyTimeout(promptId)
                mainHandler.post {
                    executeInWebView(promptId, promptText, targetUrl)
                }
            } else {
                notifyMasterDone(promptId, accountCode, false)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun scheduleSafetyTimeout(promptId: Long) {
        safetyTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            Thread {
                postPromptResponse(promptId, false, "", "Worker timeout after 75s")
            }.start()
            notifyMasterDone(promptId, currentAccountCode, false)
            if (!isLockedAccount) releaseWebViewAndStop()
        }
        safetyTimeoutRunnable = r
        mainHandler.postDelayed(r, 75_000L)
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
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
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
                if (url != null && url.startsWith("http")) {
                    SoulyNetConfig(this@BaseAccountWorkerService).saveAccountUrl(currentAccountCode, url)
                }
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
            safetyTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            Thread {
                postPromptResponse(promptId, ok, responseText, errorMsg)
                mainHandler.post {
                    CookieManager.getInstance().flush()
                    notifyMasterDone(promptId, currentAccountCode, ok)
                    if (!isLockedAccount) {
                        mainHandler.postDelayed(idleShutdownRunnable, 2000L)
                    } else {
                        mainHandler.postDelayed(idleShutdownRunnable, 15_000L)
                    }
                }
            }.start()
        }

        @JavascriptInterface
        fun onAutoConfirmed(buttonLabel: String, pageUrl: String) {
            Thread {
                postAutoConfirmLog(buttonLabel, pageUrl)
            }.start()
        }
    }

    private fun notifyMasterDone(promptId: Long, accountCode: String, ok: Boolean) {
        val doneIntent = Intent(this, SoulyNetMasterService::class.java).apply {
            action = SoulyNetMasterService.ACTION_WORKER_DONE
            putExtra(EXTRA_PROMPT_ID, promptId)
            putExtra(EXTRA_ACCOUNT_CODE, accountCode)
            putExtra(EXTRA_WORKER_OK, ok)
        }
        runCatching { startService(doneIntent) }
    }

    private fun releaseWebViewAndStop() {
        runCatching { CookieManager.getInstance().flush() }
        webView?.stopLoading()
        webView?.destroy()
        webView = null
        stopSelf()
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
        runCatching { CookieManager.getInstance().flush() }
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
        const val EXTRA_KEEP_ALIVE_LOCK = "keep_alive_lock"
        const val EXTRA_WORKER_OK = "worker_ok"
    }
}
