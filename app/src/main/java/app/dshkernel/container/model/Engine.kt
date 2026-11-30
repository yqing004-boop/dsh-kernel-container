package app.dshkernel.container.model

import java.util.UUID

/**
 * 一个 DSH 引擎端点。
 * baseUrl 形如 http://127.0.0.1:3080（不带结尾斜杠）。
 */
data class Engine(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val token: String = ""
) {
    val host: String
        get() = baseUrl.substringAfter("://").substringBefore("/").substringBefore(":")

    val port: Int
        get() = baseUrl.substringAfter("://").substringBefore("/")
            .substringAfter(":", "80").toIntOrNull() ?: 80

    val tokenUrl: String
        get() = "$baseUrl/?token=$token"
}

/** 连接诊断的单个阶段 */
data class Stage(
    val label: String,
    val state: State = State.PENDING,
    val detail: String = ""
) {
    enum class State { PENDING, RUNNING, OK, FAIL }

    val icon: String
        get() = when (state) {
            State.PENDING -> "○"
            State.RUNNING -> "◌"
            State.OK -> "✓"
            State.FAIL -> "✗"
        }
}

/** 一次完整诊断的结果 */
data class Diagnosis(
    val stages: List<Stage> = emptyList(),
    val engineVersion: String? = null,
    val ok: Boolean = false,
    val token: String? = null
)
