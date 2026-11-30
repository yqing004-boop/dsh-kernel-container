package app.dshkernel.container.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.dshkernel.container.core.HealthProbe
import app.dshkernel.container.model.Engine
import app.dshkernel.container.ui.theme.StatusColors
import kotlinx.coroutines.delay

/**
 * 全屏承载 dsh 官方 Web UI。
 *
 * 鉴权链路：token → 303 → Set-Cookie(HttpOnly)。先在网络层把 cookie 拿到，
 * 灌进 WebView 的 CookieManager，再加载根路径，避免停在 401 空白页。
 *
 * 调试：顶部色条点一下展开，能看到 WebView 的 console error 与 HTTP 错误，
 * 页面上万一白屏可以凭这些行定位是哪一步挂的。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewScreen(
    engine: Engine,
    onExit: () -> Unit
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var status by remember { mutableStateOf(StatusColors.warn) }
    var showBar by remember { mutableStateOf(false) }

    var phase by remember { mutableStateOf("正在建立会话…") }
    var targetUrl by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    val logs = remember { mutableStateListOf<String>() }

    fun log(line: String) {
        if (logs.size > 40) logs.removeAt(0)
        logs.add(line)
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    LaunchedEffect(attempt) {
        phase = "正在建立会话…"
        loaded = false
        logs.clear()
        val token = engine.token.ifBlank { HealthProbe.discoverToken(engine.host).orEmpty() }
        val primed = if (token.isNotBlank()) HealthProbe.primeSession(engine.baseUrl, token) else false
        log("token=${if (token.isBlank()) "无" else token.take(8) + "…"} cookie=${if (primed) "已注入" else "未取到"}")
        targetUrl = engine.baseUrl + "/"
        phase = ""
    }

    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onExit()
    }

    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (showBar) 40.dp else 3.dp)
                .background(status)
        ) {
            if (showBar) {
                TextButton(onClick = onExit, modifier = Modifier.align(Alignment.CenterStart)) {
                    Text("返回", color = Color.White)
                }
                TextButton(onClick = { attempt++ }, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Text("重载", color = Color.White)
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val self = this
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            mediaPlaybackRequiresUserGesture = false
                            allowFileAccess = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(self, true)
                        }
                        WebView.setWebContentsDebuggingEnabled(true)

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                view?.evaluateJavascript(
                                    "window.addEventListener('error',function(e){console.error('JSERR '+e.message+' @ '+e.filename+':'+e.lineno)});" +
                                        "window.addEventListener('unhandledrejection',function(e){console.error('PROMISE '+e.reason)});",
                                    null
                                )
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                status = StatusColors.ok
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: android.webkit.WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    status = StatusColors.fail
                                    log("主文档失败 ${error?.description}")
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                response: WebResourceResponse?
                            ) {
                                super.onReceivedHttpError(view, request, response)
                                if (response != null && response.statusCode >= 400) {
                                    log("HTTP ${response.statusCode} ${request?.url?.path?.takeLast(60)}")
                                }
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                                val text = msg?.message() ?: return false
                                if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                                    text.startsWith("JSERR") || text.startsWith("PROMISE")
                                ) {
                                    log("${text.take(120)} @${msg.lineNumber()}")
                                }
                                return false
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                callback: ValueCallback<Array<Uri>>?,
                                params: FileChooserParams?
                            ): Boolean {
                                fileCallback?.onReceiveValue(null)
                                fileCallback = callback
                                val intent = params?.createIntent() ?: return false
                                return try {
                                    filePicker.launch(intent)
                                    true
                                } catch (e: Exception) {
                                    fileCallback = null
                                    false
                                }
                            }
                        }

                        setOnLongClickListener {
                            showBar = !showBar
                            true
                        }

                        webView = this
                    }
                },
                update = { wv ->
                    val url = targetUrl
                    if (!loaded && url != null) {
                        log("load $url")
                        wv.loadUrl(url)
                        loaded = true
                    }
                }
            )

            if (phase.isNotEmpty()) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(strokeWidth = 2.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(phase, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // 日志面板：顶部色条点一下开关
            if (showBar) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .align(Alignment.BottomCenter)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.97f))
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text("诊断日志（${logs.size}）", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    if (logs.isEmpty()) {
                        Text("暂无错误", style = MaterialTheme.typography.labelSmall)
                    } else {
                        logs.forEach {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }
}
