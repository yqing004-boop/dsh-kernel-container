package app.dshweb.shell

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 最小壳：打开 dsh Web UI。
 *
 * token：启动时向 127.0.0.1:3081/token 取；失败用上次地址，页面提示未授权时自动重试。
 *
 * 长对话保护（guard.js 注入）：
 *   每 20 秒统计消息节点数与 JS 堆；
 *   节点 > 600 → 折叠老消息（只 display:none，不删 DOM）；
 *   节点 > 1800 且 5 秒无 DOM 变化 → 记滚动位置后重载。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var bar: LinearLayout
    private lateinit var input: EditText
    private lateinit var prefs: SharedPreferences
    private var retried = 0

    private val handler = Handler(Looper.getMainLooper())
    private var guard: String = ""
    private var watching = false

    private val FOLD_AT = 600
    private val FOLD_KEEP = 200
    private val RELOAD_AT = 1800

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        web = findViewById(R.id.web)
        bar = findViewById(R.id.bar)
        input = findViewById(R.id.input)
        guard = runCatching {
            assets.open("guard.js").bufferedReader().readText()
        }.getOrDefault("")

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectGuard(view)
                restoreScroll(view)
                // 未授权自动重试
                view?.evaluateJavascript(
                    "(document.body && document.body.innerText || '').slice(0,120)"
                ) { text ->
                    if ((text ?: "").contains("authentication required") && retried < 2) {
                        retried++
                        toast("未授权，正在重新取 token…")
                        loadWithToken(force = true)
                    }
                }
            }
        }
        web.webChromeClient = WebChromeClient()
        web.setOnLongClickListener {
            bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            true
        }

        findViewById<Button>(R.id.btnOpen).setOnClickListener {
            val u = input.text.toString().trim()
            if (u.isNotEmpty()) {
                retried = 0
                prefs.edit().putString("url", u).apply()
                web.loadUrl(u)
            }
        }
        findViewById<Button>(R.id.btnReload).setOnClickListener { reloadKeepingScroll() }
        findViewById<Button>(R.id.btnFold).setOnClickListener {
            web.evaluateJavascript("__dshg ? __dshg.fold($FOLD_KEEP) : 0") { n ->
                toast("已折叠 ${(n ?: "0").trim('"')} 条老消息")
            }
        }
        findViewById<Button>(R.id.btnHide).setOnClickListener { bar.visibility = View.GONE }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                findViewById<Button>(R.id.btnOpen).performClick()
                true
            } else false
        }

        loadWithToken(force = false)
        startWatch()
    }

    private fun injectGuard(view: WebView?) {
        if (guard.isBlank()) return
        view?.evaluateJavascript(guard, null)
    }

    private fun restoreScroll(view: WebView?) {
        val y = prefs.getInt("scroll", 0)
        if (y <= 0) return
        view?.postDelayed({
            view.evaluateJavascript("__dshg && __dshg.restore($y)", null)
        }, 1500)
    }

    private fun reloadKeepingScroll() {
        web.evaluateJavascript(
            "(document.scrollingElement||document.documentElement).scrollTop"
        ) { v ->
            val y = v?.trim('"')?.toFloatOrNull()?.toInt() ?: 0
            prefs.edit().putInt("scroll", y).apply()
            web.reload()
        }
    }

    private fun startWatch() {
        if (watching) return
        watching = true
        handler.post(object : Runnable {
            override fun run() {
                web.evaluateJavascript("__dshg ? JSON.stringify(__dshg.stats()) : ''") { raw ->
                    val s = raw ?: ""
                    if (s.length > 10) {
                        val nodes = num(s, "nodes")
                        val idle = num(s, "idleMs")
                        when {
                            nodes >= RELOAD_AT && idle > 5000 -> {
                                toast("消息过多，正在自动刷新…")
                                reloadKeepingScroll()
                            }
                            nodes >= FOLD_AT -> {
                                web.evaluateJavascript("__dshg.fold($FOLD_KEEP)", null)
                            }
                        }
                    }
                }
                handler.postDelayed(this, 20_000)
            }
        })
    }

    private fun num(json: String, key: String): Int =
        Regex("\"$key\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun loadWithToken(force: Boolean) {
        val saved = prefs.getString("url", "").orEmpty()
        Thread {
            val res = fetchTokenUrl()
            runOnUiThread {
                val target = res.first ?: saved.ifBlank { "http://127.0.0.1:3080/" }
                if (res.first == null && res.second != null) {
                    toast("取 token 失败：${res.second}")
                }
                input.setText(target)
                web.loadUrl(target)
            }
        }.start()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun fetchTokenUrl(): Pair<String?, String?> = try {
        val conn = java.net.URL("http://127.0.0.1:3081/token")
            .openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 2000
        conn.readTimeout = 2000
        val code = conn.responseCode
        val body = if (code in 200..299) {
            conn.inputStream.bufferedReader().readText()
        } else {
            conn.errorStream?.bufferedReader()?.readText().orEmpty()
        }
        conn.disconnect()
        val url = Regex("\"url\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        if (url != null) Pair(url, null) else Pair(null, "HTTP $code ${body.take(60)}")
    } catch (e: Exception) {
        Pair(null, "${e.javaClass.simpleName}: ${e.message}")
    }

    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onPause() {
        prefs.edit().putString("url", web.url ?: input.text.toString()).apply()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }
}
