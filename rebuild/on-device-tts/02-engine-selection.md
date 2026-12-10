# 端侧引擎与模型选型（附一手来源）

目标：中文小说朗读，手机本地合成。硬约束是「能随商业 APP 分发」+「在骁龙 8 Gen 2 级别设备上首包够快」。
标注：✅ 已核实（有来源） / ⚠️ 估算或未披露，需自行核对。

## 一、候选对比

| 引擎 / 模型 | 中文 | 许可 | 体积 | 零样本克隆 | 流式 | 移动端落地 | 判定 |
|---|---|---|---|---|---|---|---|
| **sherpa-onnx + ZipVoice distill int8 (zh-en)** | ✅ 中英双语模型 ✅ | 运行时许可需核对仓库 LICENSE ⚠️；模型另计 ⚠️ | 文档未披露，需下载后量 ⚠️ | ✅ 需参考音频 **且** 参考文本 | ❌ 离线整段 | ✅ 有 Android API（Kotlin/Java/Dart/C++） | **首选**：保留现有 Voice 语义 |
| sherpa-onnx + `vits-melo-tts-zh_en` | ✅ 中英 | MeloTTS 主体 MIT ✅ | 未披露 ⚠️ | ❌ 固定音色 | VITS 可流式 ⚠️ | ✅ 同上 | 备选：音质优先、放弃克隆 |
| sherpa-onnx + `kokoro-multi-lang-v1_1`（103 说话人） | ✅ 中英 | Apache-2.0 ✅ | 未披露 ⚠️ | ❌ 固定音色 | ❌ | ✅ 同上 | 备选：多音色、体积小 |
| sherpa-onnx + `matcha-icefall-zh-baker` | ✅ 中文女声 | ⚠️ | 未披露 ⚠️ | ❌ | ✅ Matcha 原生流式 | ✅ 同上 | 备选：要流式降首包 |
| Piper1 `zh_CN-huayan-medium` / `x_low` | ✅ | **GPL-3.0** ✅ | 63 MB / 18 MB ✅ | ❌ | ❌ | 无官方 Android 构建，需 JNI/NDK + ONNX Runtime ✅ | 仅在明确接受 GPL 时用 |
| CosyVoice2-0.5B（现役） | ✅ | Apache-2.0 ✅ | 约 3.5 GB 资产 ✅ | ✅ | 弱 | ❌ 手机放不下 | 留在 PC 端作高质量档 |

**怎么选**（与 `04-rebuild-steps.md` §P0 对应）：

- 要保留「一段参考音频决定整本书音色」这个产品语义 → 只有 ZipVoice 一类克隆模型，直接选它，接受它是非流式、整段返回。
- 可以放弃克隆、换成固定音色 → Kokoro（103 说话人，Apache-2.0）或 MeloTTS zh_en（MIT），体积更小、首包更快、音色可挑选。
- 必须 GPL 才行的场景 → Piper huayan，但要处理 GPL-3.0 的分发义务与各 voice 自己的许可文件。
- 想两端兼顾（手机快 + 偶尔高音质） → 手机端用轻量模型，PC 端 CosyVoice2 保留为「精修档」，两端 manifest 同构所以能互相替换。

## 二、运行时与推理后端的结论

- **ONNX Runtime + XNNPACK EP** 是 Android/iOS 上最省事的 ONNX 推理路径 ✅（XNNPACK 官方文档说明其加速 Arm 平台的浮点算子，Android 预编译包发布在 Maven）。
- **INT8 静态量化**可用官方 quantization 工具做（minmax / entropy / percentile 三种校准）✅；量化会带来一定音质损失，需实测。
- **QNN / AI Hub** 是想吃满 Hexagon NPU 的路子 ⚠️：SNPE/QNN 支持 INT8/INT4 与 HTP 加速，但需要在目标芯片上编译与调优，且 TTS 模型算子覆盖情况要逐个验证 —— 把它当 P2 的优化项，不当 P0 的前提。
- **sherpa-onnx 本身就是 ONNX Runtime 之上的封装** ✅，已提供 Android 示例与 Android APK（KittenTTS TTS Engine）✅，用它等于省掉一层胶水。

## 三、事实与来源

| 事实 | 来源 |
|---|---|
| sherpa-onnx 支持的 TTS 模型：VITS / Matcha / Kokoro / ZipVoice / PocketTTS / SupertonicTTS / KittenTTS / Piper 转换 / MMS | https://k2-fsa.github.io/sherpa/onnx/tts/index.html |
| 中文模型：`matcha-icefall-zh-baker`、`vits-melo-tts-zh_en`、`kokoro-multi-lang-v1_1`（中英 103 说话人）、`aishell3` 等 | 同上 |
| sherpa-onnx 提供 Android/iOS/JS 等多语言 API；有预训练模型 RTF 专页（Raspberry Pi 4 实测） | https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/rtf.html |
| ZipVoice：离线零样本克隆，**必须** `--reference-audio` + `--reference-text`（文本不匹配音质明显下降），使用 `vocos_24khz.onnx` 声码器（24 kHz），提供 int8 量化模型（`encoder.int8.onnx` / `decoder.int8.onnx`），**不支持流式** | https://csukuangfj.github.io/sherpa/onnx/tts/zipvoice.html |
| Piper1 许可为 **GPL-3.0**；中文 huayan medium 约 63 MB、x_low 约 18 MB；中文采样率 22 050 Hz；输出单声道 16-bit PCM WAV；**无官方 Android 构建**，需自行用 C/C++ API + JNI 适配 | https://github.com/OHF-Voice/piper1-gpl 、https://github.com/OHF-Voice/piper1-gpl/blob/main/docs/COMMERCIAL_USE.md |
| Piper 声音模型的体积明细（含 `size_bytes`）与各自许可 | https://huggingface.co/rhasspy/piper-voices/blob/main/voices.json |
| MeloTTS 许可 **MIT**，支持中英，README 未提供 ONNX 导出与手机端部署说明（sherpa-onnx 侧已提供转好的 `vits-melo-tts-zh_en`） | https://github.com/myshell-ai/MeloTTS |
| XNNPACK EP 加速 Android/iOS 的 ONNX 推理，Android 预编译包在 Maven | https://onnxruntime.ai/docs/execution-providers/Xnnpack-ExecutionProvider.html |
| ONNX Runtime 提供 INT8 静态量化工具与校准方法 | https://onnxruntime.ai/docs/performance/model-optimizations/quantization.html |
| 骁龙 8 Gen 2：4nm，1+4+3（1×Cortex-X3 3.2 GHz + 4×A715 + 3×A510），Hexagon NPU 为标量/向量/张量加速器融合架构 | https://www.qualcomm.com/content/dam/qcomm-martech/dm-assets/documents/Snapdragon-8-Gen-2-Product-Brief.pdf |
| CosyVoice2-0.5B 许可与模型规格 | https://github.com/FunAudioLLM/CosyVoice 、本仓库 `data/models/CosyVoice2-0.5B/README.md` |

## 四、必须自查的 4 件事（写代码前做）

1. **许可自查**：确认所选引擎 + 模型的组合可随商业 APP 分发。
   - Piper 仓库的 `docs/LICENSING.md`、`docs/COMMERCIAL_USE.md` 逐条读；
   - sherpa-onnx 运行时看仓库 LICENSE；模型看其模型卡；
   - 每个 voice 单独授权，别以为「仓库开源」等于「声音可商用」。
2. **体积自查**：把模型文件实际大小量出来（`voices.json` 的 `size_bytes` 或下载后 `ls -l`），决定进 APK 还是首次下载到 app 私有目录（推荐后者）。
3. **首包与 RTF 自测**：先在桌面用 `sherpa-onnx` 跑通并量 RTF，再用官方 Android APK 或 Termux + onnxruntime 在目标机上量首包延迟。**桌面数据不能替代手机数据。**
4. **音质基线**：把候选模型在同一段小说文本上的输出与现有 CosyVoice2 产物 A/B 试听，端侧模型音质回落是可预期风险（见 `05-risks.md`）。

## 五、延迟量级参考（⚠️ 估算，仅作预期管理）

以下为量级估算，**不是实测值**，验收请用 `04-rebuild-steps.md` §P2 的判据：

| 环节 | 量级 |
|---|---|
| 文本前端（切句、词典） | 10–50 ms |
| 声学模型（整段，INT8） | 100–400 ms |
| 声码器首包 | 30–100 ms |
| **端到端首包** | **约 150–500 ms** |
| 非流式整段（150–180 字）产出 | 约 0.6–1.5 s |

即：端侧首包优于「云端 TTS 的网络往返 + 服务端合成」，但**不一定优于**「PC 端已生成好的音频直接播放」—— 这正是端侧版要靠「预合成下一段 + 本地缓存」补上的差距。
