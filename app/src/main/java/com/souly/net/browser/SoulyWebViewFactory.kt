package com.souly.net.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.*
import com.souly.net.core.AdBlockEngine
import com.souly.net.core.AutoConfirmEngine
import com.souly.net.core.SoulyNetConfig
import com.souly.net.core.SoulyWebSuiteJs

object SoulyWebViewFactory {

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 8.1.0; CPH1909) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    fun create(
        context: Context,
        config: SoulyNetConfig,
        accountCodeProvider: () -> String = { "Account-1" },
        onPageProgress: ((Int) -> Unit)? = null,
        onPageStartedUrl: ((String) -> Unit)? = null,
        onPageFinishedUrl: ((String, String) -> Unit)? = null,
        onCreatePopupWindow: ((WebView, Message?) -> Boolean)? = null,
        onShowFileChooserCallback: ((ValueCallback<Array<Uri>>?, WebChromeClient.FileChooserParams?) -> Boolean)? = null,
        onDownloadUrl: ((url: String, userAgent: String, contentDisposition: String, mimeType: String) -> Unit)? = null,
        bridge: Any? = null
    ): WebView {
        val webView = WebView(context)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        applyModeSettings(webView, config)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        if (bridge != null) {
            webView.addJavascriptInterface(bridge, "SoulyNetBridge")
        }

        if (onDownloadUrl != null) {
            webView.setDownloadListener { url, ua, contentDisposition, mimeType, _ ->
                if (!url.isNullOrBlank()) {
                    onDownloadUrl(url, ua ?: MOBILE_UA, contentDisposition ?: "", mimeType ?: "*/*")
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onPageProgress?.invoke(newProgress)
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (view != null && onCreatePopupWindow != null) {
                    return onCreatePopupWindow.invoke(view, resultMsg)
                }
                return super.onCreateWindow(view, isDialog, isUserGesture, resultMsg)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (onShowFileChooserCallback != null) {
                    return onShowFileChooserCallback.invoke(filePathCallback, fileChooserParams)
                }
                return super.onShowFileChooser(webView, filePathCallback, fileChooserParams)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                val handled = AutoConfirmEngine.handlePermissionRequest(
                    context = context,
                    enabled = config.autoConfirmEnabled,
                    accountCode = accountCodeProvider(),
                    pageUrl = webView.url ?: "about:blank",
                    request = request
                )
                if (!handled) {
                    super.onPermissionRequest(request)
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val handled = AutoConfirmEngine.handleGeolocation(
                    context = context,
                    enabled = config.autoConfirmEnabled,
                    accountCode = accountCodeProvider(),
                    origin = origin,
                    callback = callback
                )
                if (!handled) {
                    super.onGeolocationPermissionsShowPrompt(origin, callback)
                }
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                val handled = AutoConfirmEngine.handleJsConfirm(
                    context = context,
                    enabled = config.autoConfirmEnabled,
                    accountCode = accountCodeProvider(),
                    url = url ?: view?.url,
                    message = message,
                    result = result
                )
                return handled || super.onJsConfirm(view, url, message, result)
            }

            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                val handled = AutoConfirmEngine.handleJsAlert(
                    context = context,
                    enabled = config.autoConfirmEnabled,
                    accountCode = accountCodeProvider(),
                    url = url ?: view?.url,
                    message = message,
                    result = result
                )
                return handled || super.onJsAlert(view, url, message, result)
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                val handled = AutoConfirmEngine.handleJsPrompt(
                    context = context,
                    enabled = config.autoConfirmEnabled,
                    accountCode = accountCodeProvider(),
                    url = url ?: view?.url,
                    message = message,
                    defaultValue = defaultValue,
                    result = result
                )
                return handled || super.onJsPrompt(view, url, message, defaultValue, result)
            }

            override fun onJsBeforeUnload(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                val handled = AutoConfirmEngine.handleJsBeforeUnload(
                    context = context,
                    enabled = config.autoConfirmEnabled,
                    accountCode = accountCodeProvider(),
                    url = url ?: view?.url,
                    result = result
                )
                return handled || super.onJsBeforeUnload(view, url, message, result)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("about:") || url.startsWith("blob:") || url.startsWith("data:")) {
                    return false
                }
                return try {
                    val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    true
                } catch (_: Exception) {
                    true
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (config.adBlockEnabled && AdBlockEngine.shouldBlock(request?.url?.toString())) {
                    com.souly.net.ui.SoulyProgressController.onBlockedRequest()
                    return AdBlockEngine.emptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null) {
                    onPageStartedUrl?.invoke(url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (config.autoConfirmEnabled) {
                    view?.evaluateJavascript(AutoConfirmEngine.AUTO_CONFIRM_SCRIPT, null)
                }
                if (config.userscriptsEnabled) {
                    view?.evaluateJavascript(config.buildAutoHideInjectorJs(), null)
                    if (SoulyNetConfig.isGeminiUrl(url)) {
                        val hideInput = config.hideWebInputEnabled && config.nativeInputBarEnabled
                        view?.evaluateJavascript(
                            SoulyWebSuiteJs.buildInitScript(
                                hideNativeInput = hideInput,
                                trimTurboEnabled = config.trimTurboEnabled,
                                trimKeepCount = config.trimDomKeepCount
                            ),
                            null
                        )
                    }
                }
                if (url != null) {
                    onPageFinishedUrl?.invoke(url, view?.title ?: url)
                }
            }
        }

        return webView
    }

    @Suppress("DEPRECATION")
    fun applyModeSettings(webView: WebView, config: SoulyNetConfig) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = config.imagesEnabled
            blockNetworkImage = !config.imagesEnabled
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = config.textZoomPercent
            userAgentString = if (config.desktopModeEnabled) DESKTOP_UA else MOBILE_UA
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            allowFileAccess = true
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            allowContentAccess = true
            databaseEnabled = true
        }
    }
}
