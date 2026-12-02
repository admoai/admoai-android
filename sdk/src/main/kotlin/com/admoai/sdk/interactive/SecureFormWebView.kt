package com.admoai.sdk.interactive

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.annotation.VisibleForTesting
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ProfileStore
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The real [BridgeTransport]: a WebView that only the form's own origin can talk to.
 *
 * - One injected object, `AdmoaiBridge`, exists only in frames of [launchOrigin]; the app listens
 *   only to the main frame of that origin and only to text messages.
 * - Every navigation the page starts is blocked, the view makes exactly one main-frame request (a GET of
 *   the launch URL) and refuses a page form POST or a second page load as a blocked navigation, no window can open, no file or content address can
 *   load, DOM storage is off and the view uses its own WebView profile where the device has one.
 * - It holds the application context; while attached to a window it borrows the parent's context
 *   (so selects and the keyboard work) and gives it back on detach, never keeping an Activity.
 *
 * Main thread only.
 */
internal class SecureFormWebView(context: Context, private val launchOrigin: String) : BridgeTransport {
    private val contextWrapper = MutableContextWrapper(context.applicationContext ?: context)
    private val appContext: Context = contextWrapper.baseContext

    /** What the app adds to its screen: a frame that keeps its place while the WebView inside is renewed. */
    private val container: FrameLayout = FrameLayout(contextWrapper)

    @VisibleForTesting
    internal var webView: WebView
        private set

    /** Test seam: answers requests the page makes, in place of the network. */
    @VisibleForTesting
    internal var testInterceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null

    private var onMessage: (String) -> Unit = {}
    private var onRendererGone: () -> Unit = {}
    private var onNavigationBlocked: () -> Unit = {}
    private var onLoadFailed: (Int?) -> Unit = {}
    private var replyProxy: JavaScriptReplyProxy? = null

    @Volatile
    private var destroyed = false
    private val launchRequested = AtomicBoolean(false)
    private val blockReported = AtomicBoolean(false)
    private val loadFailReported = AtomicBoolean(false)

    @Volatile
    private var launchUrl: String? = null

    override val view: View get() = container

    private var onScreenChanged: (Boolean) -> Unit = {}
    private val visibleRect = android.graphics.Rect()

    override var isOnScreen: Boolean = false
        private set

    // While attached, every frame re-checks whether any part of the form is on screen (cheap: one
    // rectangle); the result is reported only when it changes.
    private val onScreenWatcher = android.view.ViewTreeObserver.OnPreDrawListener {
        updateOnScreen()
        true
    }

    private fun updateOnScreen(detaching: Boolean = false) {
        // While it is being detached, a view still reports itself attached: [detaching] says it is not.
        val now = !destroyed && !detaching && container.isAttachedToWindow && container.isShown &&
            container.getGlobalVisibleRect(visibleRect) && !visibleRect.isEmpty
        if (now == isOnScreen) return
        isOnScreen = now
        onScreenChanged(now)
    }

    override fun setOnScreenChanged(listener: (Boolean) -> Unit) {
        onScreenChanged = listener
    }

    init {
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                (v.parent as? View)?.context?.let { contextWrapper.baseContext = it }
                v.viewTreeObserver.addOnPreDrawListener(onScreenWatcher)
                updateOnScreen()
            }

            override fun onViewDetachedFromWindow(v: View) {
                v.viewTreeObserver.removeOnPreDrawListener(onScreenWatcher)
                updateOnScreen(detaching = true)
                contextWrapper.baseContext = appContext
            }
        })
        webView = newWebView()
        container.addView(webView, match())
    }

    /**
     * Replaces a WebView whose renderer is gone with a fresh one in the same frame, so the view the
     * app holds stays valid. The new WebView loads nothing until [load].
     */
    override fun renew() {
        if (destroyed) return
        retire(webView)
        replyProxy = null
        launchRequested.set(false)
        blockReported.set(false)
        loadFailReported.set(false)
        webView = newWebView()
        container.addView(webView, match())
    }

    private fun newWebView(): WebView {
        val created = WebView(contextWrapper)
        useOwnProfile(created)
        configure(created.settings)
        CookieManager.getInstance().setAcceptThirdPartyCookies(created, false)
        // Every callback checks that its WebView is still the current one: a retired WebView never
        // speaks for the form that replaced it.
        created.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Cancelling a main-frame navigation the page started never reaches onPageStarted, so the
                // app must be told here (at most once). The SDK's own loadUrl does not come through here.
                if (request.isForMainFrame && view === webView) reportBlocked()
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.isForMainFrame && !mainFrameAllowed(request)) {
                    reportBlockedOnMain(view)
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        204,
                        "No Content",
                        emptyMap(),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                return testInterceptor?.invoke(request)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val launch = launchUrl ?: return
                if (view !== webView) return
                if (url == null || url == "about:blank" || MainFrameGuard.sameAddress(url, launch)) return
                view.stopLoading()
                reportBlocked()
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                val status = errorResponse.statusCode
                if (request.isForMainFrame && status >= 400 && view === webView) reportLoadFailed(status)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && view === webView) reportLoadFailed(null)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Only the current WebView speaks for the form; a retired one is already gone.
                if (view === webView) onRendererGone()
                return true
            }
        }
        // Nothing the page asks for reaches the viewer as a system prompt: windows, camera, microphone,
        // location, file pickers and JavaScript dialogs are all refused without any UI.
        created.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean = false

            override fun onPermissionRequest(request: PermissionRequest) = request.deny()

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, false, false)
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                filePathCallback.onReceiveValue(null)
                return true
            }

            override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.confirm()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.cancel()
                return true
            }

            override fun onJsPrompt(
                view: WebView,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult
            ): Boolean {
                result.cancel()
                return true
            }

            override fun onJsBeforeUnload(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.confirm()
                return true
            }
        }
        // A long press on a link or an image opens no preview or menu; text fields keep theirs (paste).
        created.setOnLongClickListener { v ->
            when ((v as WebView).hitTestResult.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
                WebView.HitTestResult.IMAGE_TYPE -> true

                else -> false
            }
        }
        WebViewCompat.addWebMessageListener(created, BRIDGE_NAME, setOf(launchOrigin)) {
                view,
                message,
                sourceOrigin,
                isMainFrame,
                proxy
            ->
            if (view === webView &&
                isMainFrame &&
                normalize(sourceOrigin.toString()) == normalize(launchOrigin) &&
                message.type == WebMessageCompat.TYPE_STRING
            ) {
                message.data?.let {
                    replyProxy = proxy
                    onMessage(it)
                }
            }
        }
        return created
    }

    private fun retire(old: WebView) {
        try {
            WebViewCompat.removeWebMessageListener(old, BRIDGE_NAME)
        } catch (_: Exception) {
            // The view is going away either way.
        }
        container.removeView(old)
        old.stopLoading()
        old.destroy()
    }

    override fun load(url: String) {
        if (destroyed) return
        // Loading the same address again (a retry) would be a same-document navigation for its
        // fragment, and nothing would be fetched: a WebView that already loaded something is renewed
        // first, so every load fetches the form page afresh.
        if (webView.url != null) renew()
        launchUrl = url
        // A load the SDK asks for (the first one, or a retry after the page failed to arrive)
        // re-arms the one-page-load guard and the load-failure report; the page itself cannot.
        launchRequested.set(false)
        loadFailReported.set(false)
        webView.loadUrl(url)
    }

    override fun send(text: String) {
        if (!destroyed) replyProxy?.postMessage(text)
    }

    override fun setOnMessage(listener: (String) -> Unit) {
        onMessage = listener
    }

    override fun setOnRendererGone(listener: () -> Unit) {
        onRendererGone = listener
    }

    override fun setOnNavigationBlocked(listener: () -> Unit) {
        onNavigationBlocked = listener
    }

    override fun setOnLoadFailed(listener: (httpStatus: Int?) -> Unit) {
        onLoadFailed = listener
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        onMessage = {}
        onRendererGone = {}
        onNavigationBlocked = {}
        onLoadFailed = {}
        onScreenChanged = {}
        replyProxy = null
        (container.parent as? ViewGroup)?.removeView(container)
        retire(webView)
        contextWrapper.baseContext = appContext
    }

    /** Runs off the main thread: only the atomic flag and the immutable launch URL are touched. */
    private fun mainFrameAllowed(request: WebResourceRequest): Boolean {
        val launch = launchUrl ?: return false
        val already = !launchRequested.compareAndSet(false, true)
        return MainFrameGuard.allow(request.method.orEmpty(), request.url.toString(), launch, already)
    }

    /** Reports a refused navigation of [source] on the main thread, only if it is still the current WebView. */
    private fun reportBlockedOnMain(source: WebView) {
        Handler(Looper.getMainLooper()).post { if (source === webView) reportBlocked() }
    }

    /** At most once per view, never after [destroy]. Main thread. */
    private fun reportBlocked() {
        if (destroyed || !blockReported.compareAndSet(false, true)) return
        onNavigationBlocked()
    }

    /** The entry page failed to load: at most once per view, never after [destroy]. Main thread. */
    private fun reportLoadFailed(httpStatus: Int?) {
        if (destroyed || !loadFailReported.compareAndSet(false, true)) return
        onLoadFailed(httpStatus)
    }

    private fun normalize(origin: String): String = origin.trimEnd('/')

    @SuppressLint("RequiresFeature")
    private fun useOwnProfile(webView: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(webView, PROFILE)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(settings: WebSettings) {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.databaseEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setGeolocationEnabled(false)
        // The text selection toolbar keeps Copy and Paste but loses the items that leave the app.
        settings.disabledActionModeMenuItems = WebSettings.MENU_ITEM_SHARE or
            WebSettings.MENU_ITEM_WEB_SEARCH or WebSettings.MENU_ITEM_PROCESS_TEXT
    }

    internal companion object {
        const val BRIDGE_NAME = "AdmoaiBridge"
        const val PROFILE = "admoai_interactive_experience"
        private fun match() =
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }
}
