package app.dshkernel.container.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * 配色对齐 DSH 官方 Web UI：
 *  - 主色用 DeepSeek 品牌蓝
 *  - 明暗跟随系统（与页面一致，不割裂）
 *  - 表面色刻意压低对比，让 dsh 自己的界面成为视觉主体
 */
private val BrandBlue = Color(0xFF4A5CE8)
private val BrandBlueDark = Color(0xFF6E7CFF)

private val LightScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E6FF),
    onPrimaryContainer = Color(0xFF101A5C),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF16181D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF16181D),
    surfaceVariant = Color(0xFFF5F6FA),
    onSurfaceVariant = Color(0xFF5A6070),
    outline = Color(0xFFD9DCE5),
    error = Color(0xFFE5484D)
)

private val DarkScheme = darkColorScheme(
    primary = BrandBlueDark,
    onPrimary = Color(0xFF06103A),
    primaryContainer = Color(0xFF232C66),
    onPrimaryContainer = Color(0xFFDDE1FF),
    background = Color(0xFF0B0E11),
    onBackground = Color(0xFFE7E9EE),
    surface = Color(0xFF12161B),
    onSurface = Color(0xFFE7E9EE),
    surfaceVariant = Color(0xFF1A1F26),
    onSurfaceVariant = Color(0xFF9BA3B4),
    outline = Color(0xFF262C35),
    error = Color(0xFFFF6369)
)

object StatusColors {
    val ok = Color(0xFF22C55E)
    val warn = Color(0xFFF59E0B)
    val fail = Color(0xFFEF4444)
    val idle = Color(0xFF9CA3AF)
}

@Composable
fun DshkcTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) DarkScheme else LightScheme
    val view = LocalView.current
    val context = LocalContext.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = scheme.background.toArgb()
            window.navigationBarColor = scheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
