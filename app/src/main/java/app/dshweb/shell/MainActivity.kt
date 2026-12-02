package app.dshweb.shell

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.os.Bundle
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
 * 最小壳：只做一件事——把 dsh 的 Web UI 打开。
 *
 * token 处理：启动时向本机 127.0.0.1:3081/token 取最新地址；
 * 取不到就用上次保存的地址，并在页面提示 authentication required 时自动重试。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var bar: LinearLayout
    private lateinit var input: EditText
    private lateinit var prefs: SharedPreferences
    private var retried = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        web = findViewById(R.id.web)
        bar = findViewById(R.id.bar)
        input = findViewById(R.id.input)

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
                // 页面若提示未授权，自动重新取一次 token 并重载（最多 2 次）
                view?.evaluateJavascript(
                    "(document.body && document.body.innerText || '').slice(0,120)"
                ) { text ->
                    val t = text ?: ""
                    if (t.contains("authentication required") && retried < 2) {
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
        findViewById<Button>(R.id.btnReload).setOnClickListener { web.reload() }
        findViewById<Button>(R.id.btnHide).setOnClickListener { bar.visibility = View.GONE }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                findViewById<Button>(R.id.btnOpen).performClick()
                true
            } else false
        }

        loadWithToken(force = false)
    }

    private fun loadWithToken(force: Boolean) {
        val saved = prefs.getString("url", "").orEmpty()
        Thread {
            val res = fetchTokenUrl()
            runOnUiThread {
                val target = res.first
                    ?: if (force && saved.isNotBlank()) saved
                    else saved.ifBlank { "http://127.0.0.1:3080/" }
                if (res.first == null && force) {
                    toast("取 token 失败：${res.second ?: "未知"}")
                } else if (res.first == null && res.second != null) {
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

    /** 从容器里的 dsh-dock-agent 取带 token 的地址；失败返回 (null, 错误原因)。 */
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
        web.destroy()
        super.onDestroy()
    }
}
