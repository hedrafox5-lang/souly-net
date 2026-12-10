package com.souly.net.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.*
import com.souly.net.core.AdBlockEngine
import com.souly.net.core.AutoConfirmEngine
import com.souly.net.core.SoulyNetConfig

object SoulyWebViewFactory {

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
        bridge: Any? = null
    ): WebView {
        val webView = WebView(context)
        applyModeSettings(webView, config)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        if (bridge != null) {
            webView.addJavascriptInterface(bridge, "SoulyNetBridge")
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
                if (url != null) {
                    onPageFinishedUrl?.invoke(url, view?.title ?: url)
                }
            }
        }

        return webView
    }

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
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            allowFileAccess = true
            allowContentAccess = true
            databaseEnabled = true
        }
    }
}
