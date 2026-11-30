package app.dshkernel.container

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.dshkernel.container.core.EngineStore
import app.dshkernel.container.model.Engine
import app.dshkernel.container.ui.DiagnosticsScreen
import app.dshkernel.container.ui.EngineListScreen
import app.dshkernel.container.ui.WebViewScreen
import app.dshkernel.container.ui.theme.DshkcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = EngineStore(applicationContext)

        setContent {
            DshkcTheme {
                AppRoot(store)
            }
        }
    }
}

private sealed interface Screen {
    data object List : Screen
    data class Diagnose(val engine: Engine) : Screen
    data class Web(val engine: Engine) : Screen
}

@Composable
private fun AppRoot(store: EngineStore) {
    val engines by store.engines.collectAsState(initial = emptyList())
    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    val scope = rememberCoroutineScope()

    // 首次启动写一个默认引擎，省得用户面对空列表
    remember(engines) {
        if (engines.isEmpty()) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    store.add(Engine(name = "本机容器", baseUrl = "http://127.0.0.1:3080"))
                }
            }
        }
        true
    }

    when (val current = screen) {
        is Screen.List -> EngineListScreen(
            engines = engines,
            onOpen = { screen = Screen.Diagnose(it) },
            onAdd = { engine -> scope.launch { withContext(Dispatchers.IO) { store.add(engine) } } },
            onDelete = { engine -> scope.launch { withContext(Dispatchers.IO) { store.remove(engine.id) } } }
        )

        is Screen.Diagnose -> DiagnosticsScreen(
            engine = current.engine,
            onReady = { ready -> screen = Screen.Web(ready) },
            onBack = { screen = Screen.List }
        )

        is Screen.Web -> WebViewScreen(
            engine = current.engine,
            onExit = { screen = Screen.List }
        )
    }
}
