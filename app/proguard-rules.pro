# 保留数据类与 Gson 反序列化的字段名（manifest / 配置）
-keepclassmembers class com.readaloud.app.** {
    <fields>;
}
-keep class com.readaloud.app.data.db.** { *; }
-keep class com.readaloud.app.tts.** { *; }

# 可选 sherpa-onnx 引擎（反射加载，避免默认构建期的编译依赖）
-keep class com.readaloud.app.sherpa.** { *; }

# media3 / ExoPlayer
-dontwarn androidx.media3.**
