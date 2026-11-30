# 保留 WebView JS 接口与 Compose 运行时相关反射
-keep class androidx.compose.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn org.jetbrains.annotations.**
