# 贡献指南

欢迎提 Issue 和 PR。当前项目仍处于 P0–P6 分阶段落地中，真机性能判据尚未完成，欢迎补测数据、修 bug 与完善文档。

## 开发环境

- JDK 17、Android SDK 34、`minSdk=26`
- Android Studio Ladybug+，或项目自带 Gradle Wrapper 8.7
- 可选：Python 3（重新生成文本管线 golden）、sherpa-onnx AAR（端侧引擎）

在根目录建 `local.properties` 指向本机 SDK；该文件已被 `.gitignore` 忽略，请勿提交。

## 基本流程

```bash
git checkout -b feature/your-topic
./gradlew :app:testDebugUnitTest
./gradlew assembleDebug
```

提交 PR 前请确认：

1. `./gradlew :app:testDebugUnitTest` 全过（当前 9 个测试类、45 个用例）。
2. 修改 `app/src/main/java/com/readaloud/app/text/` 下文本管线时，同步运行 `tools/verify/README.md` 的 golden 比对，确认与 `rebuild/on-device-tts/assets/text_pipeline.py` 仍逐行一致。
3. 不提交 `local.properties`、`app/libs/*.aar`、`*.onnx`、`*.tar.bz2`、`.tooling/`、`app/build/` 或本机截图。
4. Kotlin 代码遵循 `kotlin.code.style=official`；新增公共行为请补单元测试。
5. PR 描述写清动机、影响范围与验证方式；涉及引擎/模型/许可的改动请同步更新 `docs/adr/` 与 `README.md`。

## 可选端侧引擎

默认构建使用系统 TTS，`src/sherpa/java` 与对应设备测试不参与编译。需要验证端侧合成时：

```bash
./gradlew assembleDebug -PenableSherpa=true
```

并自行准备 `app/libs/sherpa-onnx.aar` 与模型文件（均不入库）。

## 许可证

本项目代码采用 MIT License，详见根目录 `LICENSE`。第三方依赖、可选引擎与模型的许可例外见 `NOTICE`；涉及模型或引擎许可的改动必须同步更新 `NOTICE` 与 `docs/adr/0006-on-device-tts-native-app.md`。
