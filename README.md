# mzxread · Android 端侧 TTS 阅读器

把小说 TXT / EPUB 导入手机，按段落朗读、高亮、跳转，并用前台服务在息屏或切后台后继续听书。文本处理全部在设备本地完成；**端侧离线合成需要可选的 sherpa-onnx 引擎，默认构建使用系统 TextToSpeech**。

> 项目状态：P0/P1/P3 的代码与本地验证已完成；P2/P5/P6 的真机性能判据（首包、RTF、内存、温升、耗电）尚未实测。详见下方「已知限制」。

## 截图

| 书架 | 阅读 | 设置 |
|---|---|---|
| ![书架](docs/screenshots/home.png) | ![阅读](docs/screenshots/reader.png) | ![设置](docs/screenshots/settings.png) |

## 功能

- 导入本地 `text/plain` 与 `application/epub+zip` 文件，也可从文件管理器「用本应用打开」。
- 段落级音频落盘：当前段高亮，点击段落从该段第一帧起播，不依赖 token 级时间戳。
- 播放控制：暂停/继续、上一段/下一段、跨章续播、0.5×–3.0× 倍速。
- 前台服务播放，切后台/息屏不中断；Android 13+ 首次启动会申请通知权限。
- 断点续读：章节进度、阅读位置本地保存，并预留可选的服务端 Position 双写。
- 书架、书签、发音词典、音色切换；音频缓存按音色隔离，按最久未访问淘汰（默认上限 1 GB）。
- 文本管线与 PC 端权威实现逐字节一致，manifest 契约固定为 `{paragraph_id, start, duration}`（秒、3 位小数、段落级）。

## 环境要求

- JDK 17
- Android SDK 34（`compileSdk=34` / `minSdk=26` / `targetSdk=34`）
- Android Studio Ladybug 或更高版本；或使用项目自带 Gradle Wrapper 8.7
- Python 3（仅重新生成文本管线 golden 时需要）

## 构建与运行

在项目根目录创建 `local.properties`（**不要提交**），写入本机 SDK 路径：

```properties
sdk.dir=/path/to/Android/Sdk
```

Windows 示例：`sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk`

构建并安装 debug 包：

```bash
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Windows 下把 `./gradlew` 换成 `gradlew.bat`。

运行单元测试：

```bash
./gradlew :app:testDebugUnitTest
```

> 当前仓库有 9 个测试类、45 个 `@Test` 用例，覆盖文本管线、EPUB 解析、WAV 读写、播放连续性/预取、导航与缓存淘汰辅助逻辑。
> instrumented 测试（`app/src/androidTest`）需要连接设备；其中 sherpa-onnx 相关用例还要求以 `-PenableSherpa=true` 构建并自备 AAR 与模型。

## 使用说明

1. 打开应用，点右下角 **导入 TXT / EPUB** 选择本地书籍。
2. 在书架点书籍进入阅读页，点段落即可从该段开始朗读；播放面板支持倍速、上下段和音色切换。
3. 「听书」页提供连续播放视图；退出应用后可通过前台通知继续控制。
4. 「发音词典」页维护替换规则，规则在合成前按长词优先应用，并记录「替换前 → 替换后」对照。
5. 从文件管理器选择「用 mzxread 打开」也可直接导入并进入阅读页。

## TTS 引擎与模型

| 构建方式 | 引擎 | 离线能力 | 说明 |
|---|---|---|---|
| 默认 | `SystemTtsEngine` | 依赖设备已安装中文 TTS 语音数据 | 无需额外 AAR；无中文语音数据时合成会失败 |
| `-PenableSherpa=true` | `SherpaOnnxTtsEngine` | 完全端侧离线 | 需自行准备 `app/libs/sherpa-onnx.aar` 与模型文件；AAR 被 `.gitignore` 排除，不会随仓库分发 |

启用端侧引擎：

```bash
./gradlew assembleDebug -PenableSherpa=true
```

`TtsEngineFactory` 通过反射加载 sherpa 引擎；未启用时主源码集不依赖 AAR，普通构建仍可通过。

模型放在应用私有目录 `filesDir/models/<pack.id>/`，目前登记的三个 pack：

| `pack.id` | 音色 | 体积 | 运行时/模型许可（见 ADR-0006） |
|---|---|---|---|
| `kokoro-int8-multi-lang-v1_1` | Kokoro 中英双语，103 音色 | 约 140 MB | Apache-2.0 |
| `vits-piper-zh_CN-chaowen-medium` | Piper 中文男声（超文） | 约 64 MB | Piper1 运行时 GPL-3.0；分发前必须复核 |
| `vits-melo-tts-zh_en` | MeloTTS 中英女声（默认） | 约 163 MB | MIT（声音模型需单独复核） |

每个目录至少包含 `model.onnx`、`tokens.txt`，以及该 pack 的 `requiredFiles`（如 `espeak-ng-data`、`voices.bin`、`lexicon.txt` / `dict`）。`vits-piper-zh_CN-huayan-medium` 仅作为旧缓存兼容目录，不再由预置音色引用。

归档地址来自 sherpa-onnx 的 `tts-models` Release。`ModelManager.downloadPack()` 已实现下载、断点续传、最多 3 次重试、SHA-256 校验（配置了校验值时）以及 tar.bz2 解压到 `filesDir/models/<pack.id>/`；书架顶部的下载图标可触发整包下载并显示进度。**当前三个 `ModelSpec.sha256` 仍为空，校验会被跳过**，正式分发前请按实际归档补齐校验值，并核对每个模型的许可。

## 项目结构

```
app/src/main/java/com/readaloud/app/
  text/          引擎无关文本管线、TXT/EPUB 解析、发音词典
  data/          Room 实体 / DAO / 仓库、manifest 编解码
  tts/           引擎接口、系统 TTS、模型目录与下载校验、引擎工厂
  scheduler/     单线程串行合成、预取、缓存淘汰
  playback/      段落级播放器、前台服务
  ui/            书架 / 阅读 / 听书 / 发音词典（Compose）
  AppContainer.kt 手写依赖装配
app/src/sherpa/java/    可选 sherpa-onnx 适配（仅 -PenableSherpa=true 参与构建）
app/src/test/           JUnit 单测、fixtures、Python golden
app/src/androidTest/    设备测试
docs/adr/               架构决策记录
docs/screenshots/       本 README 使用的截图
tools/verify/           golden 生成与逐行校验脚本
rebuild/on-device-tts/  原始重建包：现状/选型/架构/步骤/风险
```

## 验证文本管线

权威实现是 `rebuild/on-device-tts/assets/text_pipeline.py`，端侧实现是 `TextPipeline.kt`，固定用例与 golden 在 `app/src/test/resources/`。重新生成并比对：

```bash
python tools/verify/make_fixtures.py
python tools/verify/generate_golden.py
./gradlew :app:testDebugUnitTest
```

无 Android SDK 时也可用纯 Kotlin 编译器逐行比对，步骤见 `tools/verify/README.md`。

## 设计约束

1. manifest 契约不变：`{paragraph_id, start, duration}`，秒、3 位小数、段落级。
2. 对齐只到段落级；不用「整章均分」冒充段落时长。
3. 离线优先：发音词典与参考音频在本地；仅模型下载与可选 Position 同步需要网络。
4. 合成单线程串行，缓存按 `(paragraphId, voiceId)` 隔离，按最久未访问淘汰，受保护章节不淘汰。

## 已知限制

- **默认构建不离线**：需要设备自带中文 TTS；真正端侧合成必须使用 `-PenableSherpa=true` 并自备 AAR 与模型。
- **性能数据缺失**：首包 P50/P95、RTF、内存峰值、温升、30 分钟续航均未做目标机实测；ADR 中的数字是目标值，不是实测值。
- **ZipVoice 尚未落地**：ADR-0006 选择 ZipVoice distill int8 作为首选模型，但代码只实现了 VITS / Kokoro 配置分支；zero-shot 克隆仍待实现。
- **模型校验未生效**：三个 `ModelSpec.sha256` 为空，`ModelManager` 会跳过校验；下载与解压已接通 UI，但完整性无法验证。
- **Piper 为 GPL-3.0**：代码已按 GPL-3.0 标注 `chaowen` preset；ADR-0006 的结论仍是「不用」。商业分发前需决定是否移除该预置音色，并履行 GPL 来源开放义务。
- **UTF-16 vs 码点**：段落偏移按 UTF-16 code unit 计算；含补充平面字符（部分生僻字 / emoji）时与 PC 端 Python 码点偏移不同，单测已在用例层守卫。
- **EPUB 为最小实现**：只按 `container.xml → OPF → spine → XHTML` 抽取正文并去标签，不处理 CSS、脚注、图片、DRM。
- **发音词典仍是字符串替换**：提供替换前后对照；拼音级多音字 / 专名处理是后续工作。
- **删除书籍不清磁盘音频**：Room 级联删除索引，但 `filesDir/audio` 下的 WAV 可能残留，需后续做孤儿文件清理。
- **外部打开去重不足**：同一文件重复打开会生成新书记录，进度不共享。

## 文档

- `docs/adr/0006-on-device-tts-native-app.md`：引擎 / 模型 / 许可结论与实测计划
- `rebuild/on-device-tts/01-current-state.md`：PC 端实现盘点与既有缺陷
- `rebuild/on-device-tts/02-engine-selection.md`：候选对比、许可、体积、来源
- `rebuild/on-device-tts/03-target-architecture.md`：模块分层与 D1–D10 决策
- `rebuild/on-device-tts/04-rebuild-steps.md`：P0–P6 完成判据
- `rebuild/on-device-tts/05-risks.md`：许可 / 延迟 / 内存 / 音质风险
- `tools/verify/README.md`：文本管线的 golden 校验流程
- `CONTRIBUTING.md`：环境与 PR 约定
- `PRIVACY.md`：权限与数据处理说明
- `NOTICE`：第三方依赖与模型许可

## 许可证

本项目代码采用 [MIT](LICENSE) 许可证。第三方依赖、可选引擎与模型的许可说明见 [NOTICE](NOTICE) 与 `docs/adr/0006-on-device-tts-native-app.md`。

> 注意：Piper1 运行时为 GPL-3.0，ZipVoice / Kokoro / MeloTTS 等模型各有独立许可；这些义务不受本项目 MIT 许可证覆盖，分发前请逐项核对。

## 发布前待办

- 补齐模型 `sha256` / `sizeBytes`；决定是否保留 GPL-3.0 的 Piper preset。
- 在目标机完成 P2/P5/P6 的数值验收。
