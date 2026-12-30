# 保留数据类与 Gson 反序列化的字段名（manifest / 配置）
-keepclassmembers class com.readaloud.app.** {
    <fields>;
}
-keep class com.readaloud.app.data.db.** { *; }
-keep class com.readaloud.app.tts.** { *; }

# media3 / ExoPlayer
-dontwarn androidx.media3.**
