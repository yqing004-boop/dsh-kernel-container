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
import androidx.appcompat.app.AppCompatActivity

/**
 * 最小壳：只做一件事——把 dsh 的 Web UI 打开。
 *
 * token 处理：启动时向本机 127.0.0.1:3081/token 取最新地址；
 * 取不到就用上次保存的地址（浏览器 cookie 还在时可直接用）。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var bar: LinearLayout
    private lateinit var input: EditText
    private lateinit var prefs: SharedPreferences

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
        web.webViewClient = WebViewClient()
        web.webChromeClient = WebChromeClient()
        web.setOnLongClickListener {
            bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            true
        }

        findViewById<Button>(R.id.btnOpen).setOnClickListener {
            val u = input.text.toString().trim()
            if (u.isNotEmpty()) {
                prefs.edit().putString("url", u).apply()
                web.loadUrl(u)
            }
        }
        findViewById<Button>(R.id.btnReload).setOnClickListener { web.reload() }
        findViewById<Button>(R.id.btnHide).setOnClickListener {
            bar.visibility = View.GONE
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                findViewById<Button>(R.id.btnOpen).performClick()
                true
            } else false
        }

        loadWithToken()
    }

    private fun loadWithToken() {
        val saved = prefs.getString("url", "").orEmpty()
        Thread {
            val fromAgent = fetchTokenUrl()
            runOnUiThread {
                val target = fromAgent
                    ?: saved.ifBlank { "http://127.0.0.1:3080/" }
                input.setText(target)
                web.loadUrl(target)
            }
        }.start()
    }

    /** 从容器里的 dsh-dock-agent 取带 token 的地址，失败返回 null。 */
    private fun fetchTokenUrl(): String? = try {
        val conn = java.net.URL("http://127.0.0.1:3081/token")
            .openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 1200
        conn.readTimeout = 1200
        val body = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        Regex("\"url\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
    } catch (e: Exception) {
        null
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
