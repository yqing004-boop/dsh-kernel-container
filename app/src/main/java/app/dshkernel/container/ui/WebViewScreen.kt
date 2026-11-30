package app.dshkernel.container.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.dshkernel.container.core.HealthProbe
import app.dshkernel.container.model.Engine
import app.dshkernel.container.ui.theme.StatusColors
import kotlinx.coroutines.delay

/**
 * 全屏承载 dsh 官方 Web UI。
 *
 * 关键点：dsh 的鉴权是「一次性 token → 303 跳转 → Set-Cookie」这条链路。
 * WebView 直接带 ?token= 时，某些情况下跳转会丢失 cookie，最终停在空白页。
 * 这里先在网络层把 cookie 拿到手，灌进 WebView 的 CookieManager，再加载根路径。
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
    var errorText by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    LaunchedEffect(attempt) {
        phase = "正在建立会话…"
        errorText = null
        loaded = false
        val token = engine.token.ifBlank {
            HealthProbe.discoverToken(engine.host).orEmpty()
        }
        val primed = if (token.isNotBlank()) {
            HealthProbe.primeSession(engine.baseUrl, token)
        } else false

        targetUrl = engine.baseUrl + "/"
        phase = if (primed) "" else "未取得会话 cookie，直接加载…"

        // 加载后再检查一次页面是否真的渲染出来
        delay(2500)
        val wv = webView
        if (wv != null) {
            wv.evaluateJavascript(
                "(function(){try{return (document.body&&document.body.innerText||'').trim().length}catch(e){return -1}})()"
            ) { value ->
                val len = value?.replace("\"", "")?.toIntOrNull() ?: -1
                if (len in 0..3) {
                    // 页面空：退回带 token 的 URL 再试一次
                    wv.loadUrl("${engine.baseUrl}/?token=$token")
                    errorText = "页面为空，已重试带 token 加载"
                }
            }
        }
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
                .height(if (showBar) 44.dp else 3.dp)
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
                factory = { context ->
                    WebView(context).apply {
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
                                    errorText = "加载失败：${error?.description ?: "未知"}"
                                }
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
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

                        webView = this
                    }
                },
                update = { wv ->
                    val url = targetUrl
                    if (!loaded && url != null) {
                        wv.loadUrl(url)
                        loaded = true
                    }
                }
            )

            // 加载中的遮罩
            if (phase.isNotEmpty()) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(strokeWidth = 2.dp)
                        androidx.compose.foundation.layout.Spacer(
                            Modifier.height(14.dp)
                        )
                        Text(phase, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            errorText?.let { msg ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp)
                        .align(Alignment.TopCenter)
                ) {
                    Text(
                        msg,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Start
                    )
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
