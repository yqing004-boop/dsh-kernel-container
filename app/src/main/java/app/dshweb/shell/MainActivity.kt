package app.dshweb.shell

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.ValueCallback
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

data class AiEntry(val name: String, val url: String, val tokenUrl: String)

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var barWrap: View
    private lateinit var input: EditText
    private lateinit var ball: TextView
    private lateinit var prefs: SharedPreferences

    private var retried = 0
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val handler = Handler(Looper.getMainLooper())
    private var guard: String = ""
    private var watching = false

    private val FOLD_AT = 600
    private val FOLD_KEEP = 200
    private val RELOAD_AT = 1800
    private val REQ_FILE = 1001

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        web = findViewById(R.id.web)
        barWrap = findViewById(R.id.barWrap)
        input = findViewById(R.id.input)
        ball = findViewById(R.id.ball)
        guard = runCatching { assets.open("guard.js").bufferedReader().readText() }.getOrDefault("")

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = true
            setSupportMultipleWindows(false)
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (guard.isNotBlank() && !isTerminal(url)) view?.evaluateJavascript(guard, null)
                if (!isTerminal(url)) restoreScroll(view) else fixTerminalViewport(view)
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

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                if (isTerminal(web.url) && request?.isForMainFrame == true) {
                    toast("加载失败：${error?.description}")
                }
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: android.webkit.HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                handler?.proceed(
                    prefs.getString("ttyd_user", "admin") ?: "admin",
                    prefs.getString("ttyd_pass", "131452") ?: "131452"
                )
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                val t = msg?.message() ?: return false
                if (isTerminal(web.url) &&
                    msg.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR
                ) toast("[js] ${t.take(100)}")
                return false
            }

            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "*/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    startActivityForResult(intent, REQ_FILE)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        setupBall()
        setupBar()
        buildKeyBar()
        ball.post { applySavedBallPos() }
        openCurrent()
        startWatch()
        if (intent?.getBooleanExtra("showMenu", false) == true) {
            ball.postDelayed({ showMenu() }, 300)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra("showMenu", false) == true) showMenu()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) {
            val cb = fileCallback
            fileCallback = null
            cb?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            )
        }
    }

    // ---------- 应用内悬浮球（可自由拖动） ----------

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
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) dragged = true
                    val maxX = (v.parent as View).width - v.width
                    val maxY = (v.parent as View).height - v.height
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.leftMargin = (startLeft + dx).coerceIn(0, maxX.coerceAtLeast(0))
                    lp.topMargin = (startTop + dy).coerceIn(0, maxY.coerceAtLeast(0))
                    v.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit()
                        .putInt("ball_x", lp.leftMargin)
                        .putInt("ball_y", lp.topMargin)
                        .apply()
                    if (!dragged) showMenu()
                    true
                }
                else -> false
            }
        }
        ball.setOnLongClickListener {
            doFold()
            true
        }
    }

    /** 恢复上次拖到的位置；没有记录时落在右下角。 */
    private fun applySavedBallPos() {
        val parent = ball.parent as? View ?: return
        val lp = ball.layoutParams as FrameLayout.LayoutParams
        val maxX = (parent.width - ball.width).coerceAtLeast(0)
        val maxY = (parent.height - ball.height).coerceAtLeast(0)
        val px = prefs.getInt("ball_x", -1)
        val py = prefs.getInt("ball_y", -1)
        lp.gravity = Gravity.TOP or Gravity.START
        if (px >= 0 && py >= 0) {
            lp.leftMargin = px.coerceIn(0, maxX)
            lp.topMargin = py.coerceIn(0, maxY)
        } else {
            val m = (16 * resources.displayMetrics.density).toInt()
            lp.leftMargin = (maxX - m).coerceAtLeast(0)
            lp.topMargin = (maxY - m).coerceAtLeast(0)
        }
        ball.layoutParams = lp
    }

    // ---------- 圆角蓝色弹窗 ----------

    private fun row(text: String, onLong: (() -> Unit)? = null, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(0xFF1A1A1A.toInt())
            setPadding(40, 34, 40, 34)
            background = resources.getDrawable(R.drawable.row_bg, theme)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = 12
            layoutParams = lp
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }

    private fun showMenu() {
        val list = loadAis()
        val current = prefs.getString("current", "dsh")

        val dlg = Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 32, 40, 28)
            background = resources.getDrawable(R.drawable.dialog_bg, theme)
        }
        val title = TextView(this).apply {
            text = "选择 AI"
            textSize = 20f
            setTextColor(0xFF2F6BFF.toInt())
            setPadding(16, 8, 16, 18)
        }
        box.addView(title)

        list.forEach { ai ->
            val mark = if (ai.name == current) "● " else "○ "
            box.addView(row(mark + ai.name, onLong = {
                dlg.dismiss()
                editOrDelete(ai)
            }) {
                dlg.dismiss()
                prefs.edit().putString("current", ai.name).apply()
                openCurrent()
            })
        }

        box.addView(row("⟳  刷新页面") { dlg.dismiss(); reloadKeepingScroll() })
        box.addView(row("🧹  瘦身（折叠老消息）") { dlg.dismiss(); doFold() })
        box.addView(row("＋  添加更多 AI") { dlg.dismiss(); addAiDialog(null) })
        box.addView(row("⚙  打开地址栏") {
            dlg.dismiss()
            barWrap.visibility = View.VISIBLE
        })
        box.addView(row(if (isOverlayRunning()) "◉  关闭悬浮在其他应用上" else "◉  悬浮在其他应用上") {
            dlg.dismiss()
            toggleOverlay()
        })

        dlg.setContentView(box)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.86).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT
            )
        }
        dlg.show()
    }

    // ---------- 增 / 改 / 删 ----------

    private fun addAiDialog(existing: AiEntry?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val nameIn = EditText(this).apply {
            hint = "名称（如 opencode）"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(existing?.name ?: "")
        }
        val urlIn = EditText(this).apply {
            hint = "地址 http://127.0.0.1:端口/"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(existing?.url ?: "")
        }
        val tokIn = EditText(this).apply {
            hint = "取 token 地址（可空）"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(existing?.tokenUrl ?: "")
        }
        box.addView(nameIn); box.addView(urlIn); box.addView(tokIn)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "添加更多 AI" else "编辑 AI")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val n = nameIn.text.toString().trim()
                val u = urlIn.text.toString().trim()
                val t = tokIn.text.toString().trim()
                if (n.isEmpty() || u.isEmpty()) { toast("名称和地址不能为空"); return@setPositiveButton }
                val list = loadAis().toMutableList()
                if (existing != null) list.removeAll { it.name == existing.name }
                list.removeAll { it.name == n }
                list.add(AiEntry(n, u, t))
                saveAis(list)
                prefs.edit().putString("current", n).apply()
                openCurrent()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun editOrDelete(ai: AiEntry) {
        val items = arrayOf("编辑", "删除", "重启 dsh 服务")
        AlertDialog.Builder(this)
            .setTitle(ai.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> addAiDialog(ai)
                    1 -> {
                        val list = loadAis().filterNot { it.name == ai.name }
                        saveAis(list)
                        if (prefs.getString("current", "") == ai.name) {
                            prefs.edit().putString("current", list.firstOrNull()?.name ?: "dsh").apply()
                            openCurrent()
                        }
                        toast("已删除 ${ai.name}")
                    }
                    2 -> serviceRestart()
                }
            }
            .show()
    }

    // ---------- 容器控制（需要 root） ----------

    private val DSP = "/data/local/Droidspaces/bin/droidspaces"

    private fun runSu(cmd: String, onDone: (Boolean, String) -> Unit) {
        toast("执行中…")
        Thread {
            val out = StringBuilder()
            var ok = false
            try {
                val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                p.inputStream.bufferedReader().forEachLine { out.appendLine(it) }
                ok = p.waitFor() == 0
            } catch (e: Exception) {
                out.append(e.javaClass.simpleName).append(": ").append(e.message)
            }
            runOnUiThread { onDone(ok, out.toString().trim().take(300)) }
        }.start()
    }



    private fun serviceRestart() {
        runSu("$DSP -n ubdsh run -- systemctl restart dsh") { ok, out ->
            toast(if (ok) "dsh 服务已重启" else "重启失败：${out.ifBlank { "无输出" }}")
            if (ok) Thread {
                Thread.sleep(3000)
                runOnUiThread { openCurrent() }
            }.start()
        }
    }

    private fun isTerminal(url: String?): Boolean = url?.contains(":7681") == true

    /** ttyd 页面没有 viewport meta，必须按设备宽度布局，否则 xterm 算错尺寸变黑屏。 */
    private fun applyViewport(url: String) {
        web.settings.apply {
            if (isTerminal(url)) {
                useWideViewPort = false
                loadWithOverviewMode = false
                textZoom = 100
                builtInZoomControls = false
                displayZoomControls = false
            } else {
                useWideViewPort = true
                loadWithOverviewMode = true
            }
        }
        showKeyBar(isTerminal(url))
    }

    /** 终端页加载后补 viewport meta，触发 resize，并注入按键助手。 */
    private fun fixTerminalViewport(view: WebView?) {
        val js = "(function(){ if(!document.querySelector('meta[name=viewport]')){" +
            "var m=document.createElement('meta');m.name='viewport';" +
            "m.content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no';" +
            "document.head.appendChild(m);}" +
            "var fire=function(){window.dispatchEvent(new Event('resize'));};" +
            "setTimeout(fire,300);setTimeout(fire,1000);setTimeout(fire,2000);" +
            "var ta=function(){return document.querySelector('.xterm-helper-textarea');};" +
            "window.__send=function(t){var e=ta();if(!e)return;e.focus();" +
            "document.execCommand('insertText',false,t);};" +
            "window.__key=function(k){var e=ta();if(!e)return;e.focus();" +
            "e.dispatchEvent(new KeyboardEvent('keydown',{key:k,bubbles:true}));};" +
            "window.__ctrl=function(c){var e=ta();if(!e)return;e.focus();" +
            "e.dispatchEvent(new KeyboardEvent('keydown',{key:c,ctrlKey:true,bubbles:true}));};" +
            "})();"
        view?.evaluateJavascript(js, null)
    }

    // ---------- 终端快捷按键条 ----------

    private lateinit var keybarWrap: View

    private fun buildKeyBar() {
        keybarWrap = findViewById(R.id.keybarWrap)
        val bar = findViewById<LinearLayout>(R.id.keybar)
        if (bar.childCount > 0) return
        val keys = listOf(
            "Esc" to "__key('Escape')",
            "Tab" to "__key('Tab')",
            "↑" to "__key('ArrowUp')",
            "↓" to "__key('ArrowDown')",
            "←" to "__key('ArrowLeft')",
            "→" to "__key('ArrowRight')",
            "^C" to "__ctrl('c')",
            "^D" to "__ctrl('d')",
            "^L" to "__ctrl('l')",
            "/" to "__send('/')",
            "|" to "__send('|')",
            "-" to "__send('-')",
            "~" to "__send('~')"
        )
        keys.forEach { (label, js) ->
            val b = TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(0xFFDDDDDD.toInt())
                gravity = Gravity.CENTER
                setPadding(26, 12, 26, 12)
                setBackgroundResource(R.drawable.row_bg)
                setOnClickListener {
                    web.evaluateJavascript("if(typeof __send==='function'){ $js }", null)
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.rightMargin = 8
            bar.addView(b, lp)
        }
    }

    private fun showKeyBar(show: Boolean) {
        keybarWrap.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ---------- 悬浮窗服务 ----------

    private fun isOverlayRunning(): Boolean =
        prefs.getBoolean("overlay", false)

    private fun toggleOverlay() {
        if (isOverlayRunning()) {
            stopService(Intent(this, FloatingService::class.java))
            prefs.edit().putBoolean("overlay", false).apply()
            toast("已关闭系统悬浮球")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            toast("请先授予「显示在其他应用上层」权限")
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }
        startForegroundService(Intent(this, FloatingService::class.java))
        prefs.edit().putBoolean("overlay", true).apply()
        toast("已开启系统悬浮球（长按球关闭）")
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
        var changed = false
        if (list.none { it.name == "dsh" }) {
            list.add(0, AiEntry("dsh", "http://127.0.0.1:3080/", "http://127.0.0.1:3081/token"))
            changed = true
        }
        if (list.none { it.name == "终端" }) {
            list.add(AiEntry("终端", "http://127.0.0.1:7681/", ""))
            changed = true
        }
        if (changed) saveAis(list)
        return list
    }

    private fun saveAis(list: List<AiEntry>) {
        prefs.edit().putString("ais", list.joinToString("\n") {
            "${it.name}\u0001${it.url}\u0001${it.tokenUrl}"
        }).apply()
    }

    // ---------- 打开 ----------

    private fun openCurrent() {
        retried = 0
        val list = loadAis()
        val current = prefs.getString("current", "dsh") ?: "dsh"
        val entry = list.firstOrNull { it.name == current } ?: list.first()
        input.setText(entry.url)
        if (entry.tokenUrl.isBlank()) { applyViewport(entry.url); web.loadUrl(entry.url); return }
        Thread {
            val res = fetchTokenUrl(entry.tokenUrl)
            runOnUiThread {
                if (res.first == null && res.second != null) toast("取 token 失败：${res.second}")
                val target = res.first ?: entry.url
                applyViewport(target)
                web.loadUrl(target)
            }
        }.start()
    }

    private fun fetchTokenUrl(tokenUrl: String): Pair<String?, String?> = try {
        val conn = java.net.URL(tokenUrl).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 2000; conn.readTimeout = 2000
        val code = conn.responseCode
        val body = if (code in 200..299) conn.inputStream.bufferedReader().readText()
        else conn.errorStream?.bufferedReader()?.readText().orEmpty()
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
            if (u.isNotEmpty()) { retried = 0; applyViewport(u); web.loadUrl(u) }
        }
        findViewById<Button>(R.id.btnReload).setOnClickListener { reloadKeepingScroll() }
        findViewById<Button>(R.id.btnHide).setOnClickListener { barWrap.visibility = View.GONE }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                findViewById<Button>(R.id.btnOpen).performClick(); true
            } else false
        }
    }

    private fun doFold() {
        web.evaluateJavascript("typeof __dshg !== 'undefined' ? __dshg.fold($FOLD_KEEP) : 0") { n ->
            val k = (n ?: "0").trim('"')
            if (k == "0") toast("消息不多，无需瘦身") else toast("已折叠 $k 条老消息")
        }
    }

    private fun scrollKey(): String = "scroll_" + (prefs.getString("current", "dsh") ?: "dsh")

    private fun restoreScroll(view: WebView?) {
        val y = prefs.getInt(scrollKey(), 0)
        if (y <= 0) return
        view?.postDelayed({ view.evaluateJavascript("typeof __dshg !== 'undefined' && __dshg.restore($y)", null) }, 1500)
    }

    private fun reloadKeepingScroll() {
        web.evaluateJavascript("(document.scrollingElement||document.documentElement).scrollTop") { v ->
            val y = v?.trim('"')?.toFloatOrNull()?.toInt() ?: 0
            prefs.edit().putInt(scrollKey(), y).apply()
            web.reload()
        }
    }

    // ---------- 长对话保护 ----------

    private fun startWatch() {
        if (watching) return
        watching = true
        handler.post(object : Runnable {
            override fun run() {
                web.evaluateJavascript("typeof __dshg !== 'undefined' ? JSON.stringify(__dshg.stats()) : ''") { raw ->
                    val s = raw ?: ""
                    if (s.length > 10) {
                        val nodes = num(s, "nodes")
                        val idle = num(s, "idleMs")
                        val scroll = num(s, "scroll")
                        if (scroll > 0) prefs.edit().putInt(scrollKey(), scroll).apply()
                        when {
                            nodes >= RELOAD_AT && idle > 5000 -> {
                                toast("消息过多，正在自动刷新…")
                                reloadKeepingScroll()
                            }
                            nodes >= FOLD_AT -> web.evaluateJavascript("typeof __dshg !== 'undefined' && __dshg.fold($FOLD_KEEP)", null)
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
