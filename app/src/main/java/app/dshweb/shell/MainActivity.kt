package app.dshweb.shell

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** 一个可切换的 AI 入口。tokenUrl 为空表示直接打开 url。 */
data class AiEntry(val name: String, val url: String, val tokenUrl: String)

/**
 * 悬浮球壳：点球 → 选 AI / 添加更多 AI；长按球 → 打开地址栏。
 * 长对话保护：guard.js 注入，自动折叠 + 超限自动刷新 + 滚动恢复。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var barWrap: View
    private lateinit var input: EditText
    private lateinit var ball: TextView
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
        barWrap = findViewById(R.id.barWrap)
        input = findViewById(R.id.input)
        ball = findViewById(R.id.ball)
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
                if (guard.isNotBlank()) view?.evaluateJavascript(guard, null)
                restoreScroll(view)
                view?.evaluateJavascript(
                    "(document.body && document.body.innerText || '').slice(0,120)"
                ) { text ->
                    if ((text ?: "").contains("authentication required") && retried < 2) {
                        retried++
                        toast("未授权，正在重新取 token…")
                        openCurrent()
                    }
                }
            }
        }
        web.webChromeClient = WebChromeClient()

        setupBall()
        setupBar()
        openCurrent()
        startWatch()
    }

    // ---------- 悬浮球 ----------

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBall() {
        var downX = 0f
        var downY = 0f
        var startLeft = 0
        var startTop = 0
        var dragged = false

        ball.setOnTouchListener { v, e ->
            val lp = v.layoutParams as FrameLayout.LayoutParams
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startLeft = lp.leftMargin; startTop = lp.topMargin
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > 12 || kotlin.math.abs(dy) > 12) dragged = true
                    lp.leftMargin = (startLeft + dx).coerceAtLeast(0)
                    lp.topMargin = (startTop + dy).coerceAtLeast(0)
                    lp.gravity = 0
                    v.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) showMenu()
                    true
                }
                else -> false
            }
        }
        ball.setOnLongClickListener {
            barWrap.visibility = if (barWrap.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            true
        }
    }

    private fun showMenu() {
        val list = loadAis()
        val current = prefs.getString("current", list.firstOrNull()?.name ?: "dsh")
        val labels = list.map { if (it.name == current) "● ${it.name}" else "   ${it.name}" }
            .toMutableList()
        labels.add("＋ 添加更多 AI")
        labels.add("⚙ 打开地址栏")

        AlertDialog.Builder(this)
            .setTitle("选择 AI")
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    in list.indices -> {
                        prefs.edit().putString("current", list[which].name).apply()
                        openCurrent()
                    }
                    list.size -> addAiDialog()
                    else -> barWrap.visibility = View.VISIBLE
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun addAiDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val nameIn = EditText(this).apply {
            hint = "名称（如 opencode）"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val urlIn = EditText(this).apply {
            hint = "地址 http://127.0.0.1:端口/"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val tokIn = EditText(this).apply {
            hint = "取 token 地址（可空，dsh 是 http://127.0.0.1:3081/token）"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText("")
        }
        box.addView(nameIn)
        box.addView(urlIn)
        box.addView(tokIn)

        AlertDialog.Builder(this)
            .setTitle("添加更多 AI")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val n = nameIn.text.toString().trim()
                val u = urlIn.text.toString().trim()
                val t = tokIn.text.toString().trim()
                if (n.isEmpty() || u.isEmpty()) {
                    toast("名称和地址不能为空")
                    return@setPositiveButton
                }
                val list = loadAis().toMutableList()
                list.removeAll { it.name == n }
                list.add(AiEntry(n, u, t))
                saveAis(list)
                prefs.edit().putString("current", n).apply()
                openCurrent()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 存储 ----------

    private fun loadAis(): List<AiEntry> {
        val raw = prefs.getString("ais", "").orEmpty()
        val list = raw.split("\n").mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val p = line.split("\u0001")
            if (p.size < 2) return@mapNotNull null
            AiEntry(p[0], p[1], p.getOrElse(2) { "" })
        }.toMutableList()
        if (list.none { it.name == "dsh" }) {
            list.add(0, AiEntry("dsh", "http://127.0.0.1:3080/", "http://127.0.0.1:3081/token"))
            saveAis(list)
        }
        return list
    }

    private fun saveAis(list: List<AiEntry>) {
        val raw = list.joinToString("\n") { "${it.name}\u0001${it.url}\u0001${it.tokenUrl}" }
        prefs.edit().putString("ais", raw).apply()
    }

    // ---------- 打开当前 AI ----------

    private fun openCurrent() {
        retried = 0
        val list = loadAis()
        val current = prefs.getString("current", "dsh") ?: "dsh"
        val entry = list.firstOrNull { it.name == current } ?: list.first()
        input.setText(entry.url)

        if (entry.tokenUrl.isBlank()) {
            web.loadUrl(entry.url)
            return
        }
        Thread {
            val res = fetchTokenUrl(entry.tokenUrl)
            runOnUiThread {
                val target = res.first ?: entry.url
                if (res.first == null && res.second != null) toast("取 token 失败：${res.second}")
                web.loadUrl(target)
            }
        }.start()
    }

    private fun fetchTokenUrl(tokenUrl: String): Pair<String?, String?> = try {
        val conn = java.net.URL(tokenUrl).openConnection() as java.net.HttpURLConnection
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

    // ---------- 地址栏 ----------

    private fun setupBar() {
        findViewById<Button>(R.id.btnOpen).setOnClickListener {
            val u = input.text.toString().trim()
            if (u.isNotEmpty()) {
                retried = 0
                web.loadUrl(u)
            }
        }
        findViewById<Button>(R.id.btnReload).setOnClickListener { reloadKeepingScroll() }
        findViewById<Button>(R.id.btnFold).setOnClickListener {
            web.evaluateJavascript("__dshg ? __dshg.fold($FOLD_KEEP) : 0") { n ->
                toast("已折叠 ${(n ?: "0").trim('"')} 条老消息")
            }
        }
        findViewById<Button>(R.id.btnHide).setOnClickListener { barWrap.visibility = View.GONE }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                findViewById<Button>(R.id.btnOpen).performClick()
                true
            } else false
        }
    }

    private fun restoreScroll(view: WebView?) {
        val y = prefs.getInt("scroll", 0)
        if (y <= 0) return
        view?.postDelayed({ view.evaluateJavascript("__dshg && __dshg.restore($y)", null) }, 1500)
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

    // ---------- 长对话保护 ----------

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
                            nodes >= FOLD_AT -> web.evaluateJavascript("__dshg.fold($FOLD_KEEP)", null)
                        }
                    }
                }
                handler.postDelayed(this, 20_000)
            }
        })
    }

    private fun num(json: String, key: String): Int =
        Regex("\"$key\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }
}
