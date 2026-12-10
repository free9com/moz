# 目标架构（手机端侧）

端侧版与 PC 端版共享同一套领域模型（见 `CONTEXT.md`）和同一套 manifest 契约；差别只在「谁来做合成」和「合成产物落在哪」。

## 一、分层

```
UI 层（阅读视图 / 听书视图）
  ├── Position（听读共用落点，本地 + 服务端双写）
  ├── 播放控制（段落跳转、倍速、当前段落高亮）
  └── 发音词典编辑
文本管线层（引擎无关，移植自 server/parsers + server/services/library.py）
  ├── 章节识别 → 段落切分（记录全书连续 char 偏移）
  ├── 发音词典应用（升级为拼音级，见 05-risks.md）
  └── 切句 + 聚合（≤180 字合成片段）
引擎适配层（重写；接口语义沿用 server/tts/__init__.py）
  └── OnDeviceTtsEngine.synthesize(text, voice_ref?) → {音频数据, duration, sample_rate}
对齐层（保留契约）
  └── manifest：{paragraph_id, start, duration}
存储层（Room / SQLite，schema 与 server/db.py 同构）
  └── books / chapters / paragraphs / positions / pronunciations / voices / audio_cache
调度层（简化重写）
  └── 按需合成 + 预合成下一段 + 本地缓存上限
```

## 二、关键决策

| # | 决策 | 理由 |
|---|---|---|
| D1 | 音频**按段落级文件**落盘（不落整章文件） | seek 直接命中文件起点，无需读整章 manifest；合成失败只重做一段；代价是文件数变多，用 hash 命名 + 索引表管理 |
| D2 | manifest 严格三字段，端侧新增信息放**新表新列** | 两端产物可互换；新列（如 `sample_rate`、`engine`、`model_id`）不进 manifest，避免破坏 `assets/manifest.schema.json` |
| D3 | 采样率**跟随模型原生**（Piper 22 050 Hz、ZipVoice 24 kHz），不重采样 | 重采样会引入额外延迟与音质损失；manifest 时长一律用「实测 PCM 帧数 ÷ 采样率」 |
| D4 | 首版落 **WAV（PCM16）**，压缩（AAC/Opus）后置 | 编码器的 pre-skip 会让 start 偏移，必须在压缩后重算 start；先把对齐做准，再省空间 |
| D5 | 倍速用播放器 `playbackRate`（ExoPlayer 走 Sonic 保音高），**废弃**服务端 atempo 变体 | 少一套 `_x1.25.ogg` 生成逻辑与磁盘占用；PC 端已生成的倍速文件仍可读（新栏目按需再生成） |
| D6 | 生成窗口从「5 万字滚动」改成「**当前段 + 预合成下一段**」 | 本地合成是毫秒级，5 万字窗口没有意义；保留「当前章优先」的直觉即可 |
| D7 | 合成**单线程串行**，播放与合成解耦（合成线程写文件，播放器只读已就绪段落） | 控制内存峰值；并发合成会抢 CPU 并让首包抖动 |
| D8 | Voice 支持两种模式并存：`fixed_speaker`（模型内置说话人）/ `reference_clone`（参考音频 + 参考文本） | ZipVoice 类模型要求「参考音频 + 匹配的参考文本」，缺一不可；`voices` 表加 `mode` 列，`reference_clone` 额外存参考文本 |
| D9 | 离线优先，模型缺失时给「下载模型」引导而非静默失败；PC 端 CosyVoice2 保留为可选「高质量档」 | 端侧是主档，云端/PC 是补充档；两端 manifest 同构所以可互换 |
| D10 | Position **本地优先 + 服务端同步**双写 | 端侧 APP 无网络时仍能续读 |

## 三、端到端数据流

```
导入书 → 解析章节/段落（Room 落库，char 偏移全书连续）
  → 用户点「听书」
  → 取 Position 所在段落
  → 查缓存：命中 → 直接播
  → 未命中 → 入合成队列（当前段优先）
  → 引擎合成 → 落盘（段落级文件）→ 写 manifest → 更新 audio_cache
  → 播放：按 manifest 高亮当前段落
  → 播放中：后台预合成后续段落（下一段优先，最多 1 段在飞）
  → 播放完当前段：若下一段未就绪 → 进入「缓冲」态并显示提示，不跳段不中断
  → 用户点段落 → 查 manifest → seek 到该段 start
  → 用户切到阅读页 → 同一段落高亮（Position 不变）
```

## 四、朗读会话状态机

端侧必然出现「当前段播完、下一段还没合成好」的窗口，所以状态机要显式表达它：

| 状态 | 进入条件 | 表现 |
|---|---|---|
| `idle` | 未开始 | 显示封面 / 开始按钮 |
| `preparing` | 队列在合成当前段 | 骨架屏 + 「准备中」 |
| `playing` | 当前段音频就绪且在播 | 段落高亮跟随 |
| `paused` | 用户暂停 | 保留段落高亮 |
| `buffering` | 当前段播完、下一段未就绪 | 保持上一段高亮 + 「即将继续」提示；**不跳段、不静默** |
| `error` | 引擎失败 / 模型缺失 / 存储写入失败 | 显示可读原因 + 重试入口；模型缺失引导下载 |

## 五、与小程序端的关系

小程序沙箱拿不到 NPU，也没有原生 TTS API（详见 `05-risks.md`）。若新栏目仍包含小程序端，可行的组合是：

- **APP 端侧合成 → 服务端落盘 → 小程序播放**：保留现有 `GET /audio` + manifest 通路，小程序端代码几乎不改；
- **APP 直连局域网服务**（保留 ADR-0003 的穿透方案）：APP 也能调 PC 端 CosyVoice2 作高质量档；
- **小程序仅做阅读与进度**：朗读音频由 APP 生成、通过云同步共享 Position。

## 六、环境与依赖清单（写代码前确认）

| 项 | 结论 |
|---|---|
| 推理运行时 | sherpa-onnx（自带 ONNX Runtime）或 ONNX Runtime + XNNPACK EP；Android 预编译包走 Maven |
| 引擎封装 | `sherpa-onnx` 提供 Kotlin/Java/Dart/C++ API，直接用它省掉一层 JNI 胶水 |
| 播放 | ExoPlayer / MediaPlayer；倍速优先 ExoPlayer（可保音高） |
| 存储 | Room（表结构与 `server/db.py` 同构）+ app 私有目录存音频与模型 |
| 模型分发 | 首次启动下载到 app 私有目录 + 完整性校验，不进 APK |
