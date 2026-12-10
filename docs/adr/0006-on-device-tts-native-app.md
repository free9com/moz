# ADR-0006：朗读合成迁移到 Android 原生 APP + 端侧 TTS

- 状态：Accepted（路线已定）；模型体积/哈希、真机首包与 RTF 为 **待实测**（见 §5）
- 日期：2026-12-05
- 关联：`rebuild/on-device-tts/`（现状、选型、架构、步骤、风险）、`rebuild/on-device-tts/assets/manifest.schema.json`（段落级 manifest 契约）

## 1. 决策

1. **形态**：Android 原生 APP（Kotlin + Jetpack Compose + Room + ExoPlayer），文本在**手机本地**合成并播放，全程离线；小程序不承担端侧推理。
2. **引擎**：`sherpa-onnx`（自带 ONNX Runtime，提供 Kotlin/Java API），走 **XNNPACK** 加速；QNN/NPU 作为后续优化项，不作为本期前提。
3. **模型**：**ZipVoice distill int8（zh-en）**，**保留「一段参考音频决定整本书音色」的 zero-shot 克隆语义**。
   - ZipVoice 必须同时提供 `参考音频 + 参考文本`，且参考文本需与音频逐字一致；不匹配会明显掉音质。
   - ZipVoice 为**非流式、整段返回**，首包靠「预合成下一段 + 本地缓存」补足。
4. **保底方案**：若真机首包/音质不可接受，切到固定音色路线（Kokoro 103 说话人 / MeloTTS zh_en），放弃克隆，换取更小体积与更快首包。
5. **PC 端 CosyVoice2 去留**：保留为「高质量精修档」，与新栏目共享同一 manifest 契约，可互相替换；不作为端侧默认。

## 2. 许可结论（写代码前冻结）

> 「仓库开源」不等于「声音可商用」；每个 voice 还需单独看授权文件。

| 候选 | 运行时许可 | 模型/声音许可 | 可否随商业 APP 分发 | 结论 |
|---|---|---|---|---|
| sherpa-onnx + ZipVoice distill int8 | 仓库 LICENSE（Apache-2.0 侧，需按所选 release 复核） | 模型卡为准（⚠️ 分发前复核） | 需按 release 逐个核对；模型卡未确认前**不上架** | **首选（保留克隆）** |
| sherpa-onnx + `kokoro-multi-lang-v1_1` | 同上 | Apache-2.0 ✅ | 可 | 备选（固定音色、体积小） |
| sherpa-onnx + `vits-melo-tts-zh_en` | 同上 | MeloTTS 主体 MIT ✅ | 可（声音模型仍需单独核对） | 备选（音质优先、放弃克隆） |
| sherpa-onnx + `matcha-icefall-zh-baker` | 同上 | ⚠️ 未逐一确认 | 待确认 | 备选（需流式时） |
| Piper1 `zh_CN-huayan-*` | **GPL-3.0** ✅ | voice 单独授权 | GPL 传染：随商业闭源分发有来源开放义务 | **不用**（除非明确接受 GPL）。代码中的 `chaowen` preset 仅作兼容/开发验证，分发前需按 GPL-3.0 处理 |
| CosyVoice2-0.5B（现役 PC） | Apache-2.0 ✅ | 项目内已用 | 仅 PC 端，不进手机 | 保留为高质量档 |

来源：
- sherpa-onnx 支持的 TTS 模型：https://k2-fsa.github.io/sherpa/onnx/tts/index.html
- ZipVoice（需 `--reference-audio` + `--reference-text`，非流式）：https://csukuangfj.github.io/sherpa/onnx/tts/zipvoice.html
- Piper1 许可 GPL-3.0：https://github.com/OHF-Voice/piper1-gpl
- Piper 商用说明：https://github.com/OHF-Voice/piper1-gpl/blob/main/docs/COMMERCIAL_USE.md
- Piper voices 体积与许可：https://huggingface.co/rhasspy/piper-voices/blob/main/voices.json
- MeloTTS（MIT）：https://github.com/myshell-ai/MeloTTS
- ONNX Runtime XNNPACK EP：https://onnxruntime.ai/docs/execution-providers/Xnnpack-ExecutionProvider.html
- INT8 量化：https://onnxruntime.ai/docs/performance/model-optimizations/quantization.html
- CosyVoice：https://github.com/FunAudioLLM/CosyVoice

## 3. 零样本克隆的取舍（明确写死）

- **保留克隆** → 只能走 ZipVoice 一类「参考音频 + 参考文本」模型；接受：非流式、首包依赖预合成、模型体积需实测、音质弱于 CosyVoice2。
- 不保留克隆 → Kokoro / MeloTTS 固定音色，体积更小、首包更快、多音色可挑，但失去「一书一音色」。
- 本 ADR 选择 **保留克隆**；`voices.mode` 字段同时支持 `fixed_speaker` / `reference_clone`，为后续切换留缝。

## 4. 模型分发与体积

- **不进 APK**：模型放 app 私有目录（`filesDir/models/`），首次使用下载 + 完整性校验 + 断点续传 + 失败重试（见 `ModelManager`）。
- 体积量化与核对方式（至少 2 个候选）：
  - **Piper 中文**：medium ≈ 63 MB、x_low ≈ 18 MB（✅ 官方 `voices.json` 的 `size_bytes` 字段）。核对：读 `voices.json` 或下载后 `ls -l`。
  - **ZipVoice distill int8**：⚠️ 文档未披露确切体积。核对：GitHub Release 资产大小 / 下载后 `ls -l`（归档解压后对各 `*.onnx` 求和）。
  - **Kokoro / MeloTTS**：⚠️ 未披露；同上以实际文件为准。
- ZipVoice 归档地址（部署时解压到 `models/zipvoice-zh-en/`）：
  `https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2`
  > 当前 `ModelCatalog` 只登记了 `kokoro` / `chaowen` / `melo` 三个 `ModelPack`，ZipVoice 尚未落地。启用前需新增对应 `ModelPack`，并填写归档的 **SHA-256** 与 **字节数**，否则 `ModelManager` 会跳过校验。

## 5. 首包延迟与 RTF 的实测计划（⚠️ 尚未在目标机执行）

目标机：骁龙 8 Gen 2 级别（4nm，1×X3 + 4×A715 + 3×A510，Hexagon NPU）。

| 指标 | 定义 | 目标 | 采集方式 |
|---|---|---|---|
| 首包 P50 / P95 | 提交文本 → 第一段可播放音频 | P50 ≤ 400 ms，P95 ≤ 800 ms | 连续 30 段（150–180 字）打点，记录 P50/P95 |
| RTF | 合成时长 ÷ 音频时长 | ≤ 0.3 | 同上样本统计均值/P95 |
| 连续 30 段 | 无崩溃、内存不持续上涨 | 通过 | Android Studio Profiler / `dumpsys meminfo` |
| 重复稳定性 | 同段合成 10 次时长偏差 | ≤ 1% | 记录各次 `durationSec` |
| 模型加载 | 冷启动 vs 二次加载 | 记录并决定是否预热 | 打点 |
| 内存峰值 | 合成 + 播放同时 | ≤ 700 MB | Profiler |
| 30 分钟续航 | 卡顿/崩溃/温升/耗电 | 留档 | 电池与温度采样 |

**红线**：没有目标机实测数据前，不写流式方案，也不把延迟数字当承诺（`05-risks.md` R2）。不达标顺序：预合成下一段 + 缓存 → 流式模型（Matcha/VITS）→ 更小模型。

## 6. 后果

- 正面：离线、无网络往返、音色可自定义、与 PC 端 manifest 同构可互换。
- 负面：音质回落（R4）、专名容错弱（R6，靠拼音级词典与可回溯替换缓解）、首包受预合成策略影响（R2）、体积与下载体验（R3/R11）。
- 本仓库已落地：文本管线（P1）、引擎接口与模型下载（P2 骨架）、段落播放与听读切换（P3）、缓存治理（P4 骨架）。**真机实测（P2/P3/P4/P5/P6）仍需在目标机完成。**
