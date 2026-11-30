package app.dshkernel.container.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dshkernel.container.core.HealthProbe
import app.dshkernel.container.model.Engine
import app.dshkernel.container.model.Stage
import app.dshkernel.container.ui.theme.StatusColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    engine: Engine,
    onReady: (Engine) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var stages by remember { mutableStateOf(listOf<Stage>()) }
    var version by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var resolvedToken by remember { mutableStateOf(engine.token) }

    LaunchedEffect(attempt) {
        failed = false
        version = null
        val result = HealthProbe.diagnose(engine) { stages = it }
        stages = result.stages
        version = result.engineVersion
        failed = !result.ok
        if (result.ok) {
            // 探测阶段使用的 token 可能与配置里的不同（自动发现），这里回填
            val tokenInConfig = engine.token
            if (tokenInConfig.isBlank()) {
                resolvedToken = HealthProbe.discoverToken(engine.host) ?: ""
            }
            delay(350)
            onReady(engine.copy(token = resolvedToken.ifBlank { engine.token }))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("连接 ${engine.baseUrl.substringAfter("://")}") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(24.dp))

            if (stages.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("正在探测…", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                stages.forEachIndexed { index, stage ->
                    StageRow(stage)
                    if (index != stages.lastIndex) Spacer(Modifier.height(14.dp))
                }
            }

            Spacer(Modifier.height(28.dp))

            version?.let {
                Text(
                    "引擎 $it",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
            }

            if (failed) {
                val reason = stages.lastOrNull { it.state == Stage.State.FAIL }?.detail ?: "未知原因"
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(14.dp)
                ) {
                    Column {
                        Text("连接失败", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = { attempt++ }) { Text("重试") }
                    TextButton(onClick = {
                        val launched = listOf(
                            "com.droidspaces.app",
                            "com.droidspaces",
                            "io.droidspaces"
                        ).any { pkg ->
                            runCatching {
                                context.startActivity(
                                    context.packageManager.getLaunchIntentForPackage(pkg)
                                )
                                true
                            }.getOrDefault(false)
                        }
                        if (!launched) {
                            Toast.makeText(context, "没找到 Droidspaces 应用，请手动打开", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("打开 Droidspaces") }
                }
            }
        }
    }
}

@Composable
private fun StageRow(stage: Stage) {
    val color = when (stage.state) {
        Stage.State.OK -> StatusColors.ok
        Stage.State.FAIL -> StatusColors.fail
        Stage.State.RUNNING -> StatusColors.warn
        Stage.State.PENDING -> StatusColors.idle
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(22.dp)
                .height(22.dp)
                .border(1.dp, color, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(stage.icon, color = color, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            stage.label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(96.dp)
        )
        Text(
            stage.detail,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
