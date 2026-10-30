package me.djyx.modularime.settings

import android.graphics.Color
import android.content.Context
import android.net.Uri
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import me.djyx.modularime.ime.OwnEditorReadbacks
import android.webkit.ClientCertRequest
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.just.agentweb.AgentWeb
import com.just.agentweb.AgentWebConfig
import com.just.agentweb.DefaultWebClient
import java.io.ByteArrayInputStream

/** Settings is the only Web surface: three fixed assets and explicitly allowlisted local app icons. */
class SettingsWebContainer(
    private val activity: ComponentActivity,
    private val onReady: () -> Unit,
    private val onCommand: (String) -> Unit,
    private val onBroken: () -> Unit,
    private val onNonEditingFocus:()->Unit={},
) {
    private class EditorWebView(context:Context,private val nonEditing:()->Unit):WebView(context){
        override fun onCreateInputConnection(info:EditorInfo):android.view.inputmethod.InputConnection? {
            val connection=super.onCreateInputConnection(info)
            if(info.inputType==android.text.InputType.TYPE_NULL)post {if(hasFocus())nonEditing()}
            return OwnEditorReadbacks.capture(this,info,connection)
        }
        override fun onDetachedFromWindow(){OwnEditorReadbacks.release(this);super.onDetachedFromWindow()}
    }
    companion object {
        private const val ORIGIN = "https://appassets.androidplatform.net"
        private const val PAGE = "$ORIGIN/assets/settings/index.html"
        private val paths = setOf("/assets/settings/index.html", "/assets/settings/app.css", "/assets/settings/app.js")
    }
    private lateinit var agent: AgentWeb
    private lateinit var web: WebView
    private val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private var destroyed = false
    private var editorFocusRevision = 0
    private var editorQueryRevision = 0
    private var documentEditorFocused = false
    val appIcons=InstalledAppIcons(activity.applicationContext)
    var loaded = false; private set
    var imeVisible = false; private set
    private val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(activity)).build()

    fun start() {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            val visible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (visible != imeVisible) { imeVisible = visible; onReady() }
            insets
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            root.addView(TextView(activity).apply {
                text = "系统 WebView 版本过旧，无法建立安全的设置连接。请更新 Android System WebView 后重新打开蓝心。"
                setPadding(32, 48, 32, 32)
            })
            return
        }
        AgentWebConfig.DEBUG = false
        // ready() installs AgentWeb's clients. Harden settings and remove its compatibility bridge
        // before any document is loaded; keep its client chain intact using the builder APIs.
        agent = AgentWeb.with(activity)
            .setAgentWebParent(root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            .closeIndicator()
            .setWebView(EditorWebView(activity,onNonEditingFocus))
            .closeWebViewClientHelper()
            .setOpenOtherPageWays(DefaultWebClient.OpenOtherPageWays.DISALLOW)
            .setWebViewClient(object : com.just.agentweb.WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !isPage(request.url.toString())
                @Deprecated("Legacy callback is blocked too")
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = !isPage(url)
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                    if (request.method == "GET") response(request.url) else blocked()
                @Deprecated("Legacy callback is blocked too")
                override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse = response(Uri.parse(url))
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    loaded = false
                    if (!isPage(url)) { view.stopLoading(); onBroken() }
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (!destroyed && isPage(url) && isPage(view.url.orEmpty())) { loaded = true; onReady() }
                }
                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) { handler.cancel() }
                override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) { handler.cancel() }
                override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) { request.cancel() }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    loaded = false; onBroken(); return true
                }
            })
            .setWebChromeClient(object : com.just.agentweb.WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
                override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) { callback.invoke(origin, false, false) }
                override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: android.webkit.WebChromeClient.FileChooserParams): Boolean {
                    callback.onReceiveValue(null); return true
                }
                override fun onCreateWindow(view: WebView, dialog: Boolean, gesture: Boolean, result: android.os.Message): Boolean = false
                override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
                override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
                override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String, result: android.webkit.JsPromptResult): Boolean { result.cancel(); return true }
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean = true
            })
            .createAgentWeb().ready().get()
        web = agent.webCreator.webView
        web.removeJavascriptInterface("agentWeb")
        web.removeJavascriptInterface("searchBoxJavaBridge_")
        web.removeJavascriptInterface("accessibility")
        web.removeJavascriptInterface("accessibilityTraversal")
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkLoads = true
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportZoom(false)
            textZoom = (activity.resources.configuration.fontScale * 100).toInt().coerceIn(80, 200)
        }
        web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        web.setDownloadListener { _, _, _, _, _ -> /* Downloads are never delegated from Web. */ }
        CookieManager.getInstance().setAcceptCookie(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        WebViewCompat.addWebMessageListener(web, "Jiayu", setOf(ORIGIN)) { view, message, sourceOrigin, isMainFrame, _ ->
            val payload = message.data
            if (!destroyed && loaded && isMainFrame && sourceOrigin.toString() == ORIGIN &&
                isPage(view.url.orEmpty()) && payload != null && payload.length <= 20000) onCommand(payload)
        }
        agent.urlLoader.loadUrl(PAGE)
    }

    private fun isPage(url: String): Boolean = url.substringBefore('#') == PAGE
    private fun response(uri: Uri): WebResourceResponse {
        if(uri.scheme=="https"&&uri.host=="appassets.androidplatform.net"&&uri.port == -1&&uri.userInfo==null&&uri.query==null&&uri.fragment==null&&uri.path==uri.encodedPath&&uri.path?.startsWith("/app-icons/")==true){
            appIcons.read(uri.path!!.removePrefix("/app-icons/"))?.let {bytes->
                return WebResourceResponse("image/png",null,200,"OK",mapOf("Cache-Control" to "no-store","X-Content-Type-Options" to "nosniff","Referrer-Policy" to "no-referrer"),ByteArrayInputStream(bytes))
            }
            return blocked()
        }
        if (uri.scheme == "https" && uri.host == "appassets.androidplatform.net" && uri.port == -1 &&
            uri.userInfo == null && uri.query == null && uri.path in paths && uri.encodedPath == uri.path) {
            loader.shouldInterceptRequest(uri)?.let { response ->
                response.responseHeaders = mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff", "Referrer-Policy" to "no-referrer")
                return response
            }
        }
        return blocked()
    }
    private fun blocked() = WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    fun evaluate(script: String) {
        if (!destroyed && loaded && ::web.isInitialized && isPage(web.url.orEmpty())) web.evaluateJavascript(script, null)
    }
    /** Only focus ownership crosses this bridge; no field value or keystroke is read. */
    fun editorFocusChanged(editing:Boolean) { editorFocusRevision++; documentEditorFocused=editing }
    fun invalidateDocumentEditorFocus() { editorFocusRevision++; editorQueryRevision++; documentEditorFocused=false }
    val editingDocument get()=documentEditorFocused
    fun withDocumentEditorFocus(appearanceOnly:Boolean=false,action:(Boolean)->Unit) {
        if(destroyed || !loaded || !::web.isInitialized || !isPage(web.url.orEmpty()))return
        val query=++editorQueryRevision
        fun readFocus(){
            val revision=editorFocusRevision
            web.evaluateJavascript("(()=>{const e=document.activeElement;if(!e||!e.isConnected||e.disabled||e.readOnly)return false;const a=document.querySelector('.native-appearance');if($appearanceOnly&&(!a||!(a.contains(e)||e.closest('[data-color-dialog]'))))return false;return e.isContentEditable||e.tagName==='TEXTAREA'||(e.tagName==='INPUT'&&['text','search','email','url','tel','password','number'].includes(e.type))})()") {value->
                if(destroyed || !loaded || query!=editorQueryRevision)return@evaluateJavascript
                // Re-read the actual DOM after newer focus events. A cached true from
                // a removed field cannot stand in for the new route's editor.
                if(revision!=editorFocusRevision){readFocus();return@evaluateJavascript}
                documentEditorFocused=value=="true"
                action(documentEditorFocused)
            }
        }
        readFocus()
    }
    fun showDocumentKeyboard() {
        if(!destroyed && documentEditorFocused && ::web.isInitialized && web.hasFocus())
            activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(web,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }
    fun appearance(dark: Boolean, canvas: Int? = null) {
        val color = canvas ?: Color.parseColor(if (dark) "#282c34" else "#eff1f5")
        root.setBackgroundColor(color)
        if (::web.isInitialized) web.setBackgroundColor(color)
        WindowInsetsControllerCompat(activity.window, root).apply {
            isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
        }
    }
    fun resume() { if (::agent.isInitialized) agent.webLifeCycle.onResume() }
    fun pause() { if (::agent.isInitialized) agent.webLifeCycle.onPause() }
    fun destroy() {
        destroyed = true; loaded = false
        appIcons.clear()
        if (::web.isInitialized && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) WebViewCompat.removeWebMessageListener(web, "Jiayu")
        if (::agent.isInitialized) agent.destroy()
    }
}
