package app.dshkernel.container.core

import app.dshkernel.container.model.Diagnosis
import app.dshkernel.container.model.Engine
import app.dshkernel.container.model.Stage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * 5 阶段连接诊断。
 * 阶段划分刻意做成可视化的：任何一步失败都能直接指出卡在哪，
 * 而不是只给一个「连不上」。
 */
object HealthProbe {

    private const val TIMEOUT = 1500

    private val cookieManager: CookieManager by lazy {
        CookieManager(null, CookiePolicy.ACCEPT_ALL).also {
            CookieHandler.setDefault(it)
        }
    }

    /** 从本地 agent 取 token（127.0.0.1:3081/token），拿不到返回 null */
    suspend fun discoverToken(host: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL("http://$host:3081/token").openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT
            conn.readTimeout = TIMEOUT
            conn.requestMethod = "GET"
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            Regex("\"token\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        }.getOrNull()
    }

    /**
     * 预先完成 token → 303 → Set-Cookie 这条链，并把拿到的 cookie 灌进 WebView。
     * 这样 WebView 只需要加载根路径，就不会停在空白页。
     */
    suspend fun primeSession(baseUrl: String, token: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL("$baseUrl/?token=$token").openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 3000
            conn.readTimeout = 6000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            runCatching { conn.inputStream?.close() }
            conn.disconnect()

            var count = 0
            val web = android.webkit.CookieManager.getInstance()
            web.setAcceptCookie(true)
            for (cookie in cookieManager.cookieStore.cookies) {
                val domain = cookie.domain.removePrefix(".")
                web.setCookie("http://$domain", "${cookie.name}=${cookie.value}; path=/")
                count++
            }
            web.flush()
            code == 200 && count > 0
        }.getOrDefault(false)
    }

    suspend fun diagnose(engine: Engine, onStage: (List<Stage>) -> Unit): Diagnosis =
        withContext(Dispatchers.IO) {
            cookieManager.cookieStore.removeAll()
            var token = engine.token
            if (token.isBlank()) {
                token = discoverToken(engine.host) ?: ""
            }

            val stages = mutableListOf(
                Stage("网络可达"),
                Stage("端口监听"),
                Stage("HTTP 响应"),
                Stage("Token 有效"),
                Stage("会话就绪")
            )

            fun update(index: Int, state: Stage.State, detail: String = "") {
                stages[index] = stages[index].copy(state = state, detail = detail)
                onStage(stages.toList())
            }

            // 1. 网络可达
            update(0, Stage.State.RUNNING)
            val t1 = System.currentTimeMillis()
            val reachable = runCatching {
                InetAddress.getByName(engine.host).isReachable(TIMEOUT)
            }.getOrDefault(false)
            if (!reachable) {
                // 127.0.0.1 的 isReachable 在部分 ROM 上恒为 false，用下面的端口探测兜底
                val loopback = engine.host == "127.0.0.1" || engine.host == "localhost"
                if (!loopback) {
                    update(0, Stage.State.FAIL, "域名解析或路由不可达")
                    return@withContext Diagnosis(stages.toList(), null, false)
                }
            }
            update(0, Stage.State.OK, "${System.currentTimeMillis() - t1}ms")

            // 2. 端口监听
            update(1, Stage.State.RUNNING)
            val t2 = System.currentTimeMillis()
            val portOpen = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(engine.host, engine.port), TIMEOUT)
                    true
                }
            }.getOrDefault(false)
            if (!portOpen) {
                update(1, Stage.State.FAIL, "容器未启动，或 dsh 服务已停止")
                return@withContext Diagnosis(stages.toList(), null, false)
            }
            update(1, Stage.State.OK, "${System.currentTimeMillis() - t2}ms")

            // 3. HTTP 响应
            update(2, Stage.State.RUNNING)
            val t3 = System.currentTimeMillis()
            val httpCode = runCatching { head(engine.baseUrl + "/") }.getOrDefault(-1)
            if (httpCode <= 0) {
                update(2, Stage.State.FAIL, "端口开着但没有 HTTP 响应（引擎半启动）")
                return@withContext Diagnosis(stages.toList(), null, false)
            }
            update(2, Stage.State.OK, "HTTP $httpCode · ${System.currentTimeMillis() - t3}ms")

            // 4. Token 有效
            update(3, Stage.State.RUNNING)
            if (token.isBlank()) {
                update(3, Stage.State.FAIL, "未取到 token：agent 未运行，或需手动填写")
                return@withContext Diagnosis(stages.toList(), null, false)
            }
            val t4 = System.currentTimeMillis()
            val tokenCode = runCatching {
                head(engine.baseUrl + "/?token=" + token, follow = false)
            }.getOrDefault(-1)
            if (tokenCode != 200 && tokenCode != 303) {
                update(3, Stage.State.FAIL, "token 无效（HTTP $tokenCode），请重新同步")
                return@withContext Diagnosis(stages.toList(), null, false)
            }
            update(3, Stage.State.OK, "${System.currentTimeMillis() - t4}ms")

            // 5. 会话就绪（跟随跳转 + cookie）
            update(4, Stage.State.RUNNING)
            val t5 = System.currentTimeMillis()
            val finalCode = runCatching {
                head(engine.baseUrl + "/?token=" + token, follow = true)
            }.getOrDefault(-1)
            if (finalCode != 200) {
                update(4, Stage.State.FAIL, "会话建立失败（HTTP $finalCode）")
                return@withContext Diagnosis(stages.toList(), null, false)
            }
            update(4, Stage.State.OK, "${System.currentTimeMillis() - t5}ms")

            val version = runCatching {
                val conn = URL("http://${engine.host}:3081/info").openConnection() as HttpURLConnection
                conn.connectTimeout = TIMEOUT
                conn.readTimeout = TIMEOUT
                val body = conn.inputStream.bufferedReader().readText()
                conn.disconnect()
                Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
            }.getOrNull()

            Diagnosis(stages.toList(), version, true, token)
        }

    private fun head(url: String, follow: Boolean = true): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT
        conn.readTimeout = TIMEOUT
        conn.instanceFollowRedirects = follow
        conn.requestMethod = "GET"
        val code = conn.responseCode
        conn.disconnect()
        return code
    }
}
