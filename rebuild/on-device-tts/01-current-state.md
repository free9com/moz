# 现状盘点：PC 端 CosyVoice2 实现

重建前必须知道现在的系统长什么样，以及哪些零件能直接搬到手机端。
行号基于当前仓库（2026-12-05），路径均相对仓库根目录。

## 一、组件地图

| 路径 | 职责 | 迁移判定 |
|---|---|---|
| `server/main.py` | ASGI 入口，挂载 `/audio`、`/voices` 静态目录 | 丢弃（端侧无服务端） |
| `server/api.py` | 全部 HTTP 路由 | 丢弃（端侧走本地 API） |
| `server/config.py` | 路径与调参常量 | 移植常量语义（窗口/分段/格式） |
| `server/db.py` | SQLite 建表与连接 | 保留 schema，Android 侧换 Room |
| `server/models.py` | Pydantic 出入参契约 | 保留语义（作为本地接口契约） |
| `server/services/library.py` | 导入、章节段落查询、Position、发音词典、文本切分 | **移植**（引擎无关） |
| `server/services/scheduler.py` | 优先队列 + 生成窗口调度 | 简化重写（端侧不需要 5 万字窗口） |
| `server/services/synthesis.py` | 分段 → 逐片合成 → 拼接 → opus → manifest | **拆分**：分段/manifest 计算移植，合成与拼接重写 |
| `server/tts/__init__.py` | `SynthesisRequest` / `SynthesisResult` / `TTSEngine` 抽象 | **保留为接口语义**，Android 侧重新实现 |
| `server/tts/cosyvoice_engine.py` | CosyVoice2-0.5B 引擎（单例 + 全局锁） | 保留在 PC 端作为高质量档；不搬手机 |
| `server/tts/audio_utils.py` | ffmpeg opus / atempo 倍速 | 丢弃（端侧用播放器变速 + 编码器） |
| `server/parsers/` | TXT/EPUB 解析、章节识别、段落切分 | **移植**（纯规则） |
| `miniprogram/utils/player.js` | 播放、`indexAtTime` 段落映射、`playFromParagraph` 跳转、倍速 | **移植为本地播放器**（换掉音频来源即可） |
| `miniprogram/utils/pagination.js` | 阅读端 300 字分页 | 保留（阅读视图） |
| `miniprogram/pages/reader/reader.js` | 阅读页、`prepareAudio`、Position 双写 | 保留逻辑 |
| `CosyVoice/`、`data/models/CosyVoice2-0.5B/` | 引擎源码与权重（约 3.5 GB） | 不搬手机 |

## 二、合成主链路（PC 端）

```
POST /api/books/{id}/listen              api.py:179
  → scheduler.ensure_window()            scheduler.py:72   窗口 = 当前位置起 5 万字
  → Scheduler.enqueue()                  scheduler.py:22   去重键 chapter:voice，按 priority 排序
  → Scheduler._run()  单线程 worker      scheduler.py:41   串行执行
  → synthesis.synthesize_chapter()       synthesis.py:35
      ├ 取参考音频路径 + 段落文本区间      synthesis.py:36-41
      ├ 取发音词典并逐段应用              synthesis.py:45-58
      ├ 切句聚合为 ≤180 字「合成片段」     library.py:141 / synthesis.py:49-58
      ├ 逐片合成（非流式）→ _tmp wav      synthesis.py:64-69
      ├ 拼接 merged.wav → to_opus        synthesis.py:71-79
      ├ 生成 manifest（时长均分 + 累加）   synthesis.py:81-90
      └ 写 audio_files（先 DELETE 同章旧行）synthesis.py:92-109
```

关键事实：

- **合成粒度**：按「≤180 字合成片段」逐片合成再拼接，既不是整章一次，也不是流式。
- **音色**：`voices` 表存参考音频路径，合成时把 wav 路径直接传给引擎做 zero-shot 克隆；预设音色 `libai`（`data/voices/libai.wav`，24 kHz / 5 秒 / 女声）在 `api.py:40` 启动时写入。
- **manifest**：只存在于 SQLite `audio_files.manifest` 列，没有独立文件；字段 `paragraph_id` / `start` / `duration`，单位秒、3 位小数，`start` 是段落在整章音频中的绝对起点。
- **时长算法**：合成片段的实测时长按其覆盖的段落数**均分**，再逐段累加（`synthesis.py:83-90`）。倍速变体的 manifest 直接除以 speed。
- **倍速实现**：服务端用 ffmpeg atempo 生成 `_x1.25.ogg` 变体，小程序靠换 URL 实现变速。
- **播放对齐**：小程序先 GET 章节详情拿 `paragraphs[].id`，再 GET `/audio` 拿 manifest，两者靠 `paragraph_id` 关联。

## 三、数据契约（要照搬到手机端的部分）

SQLite 表（`server/db.py:9-110`）：

| 表 | 关键字段 |
|---|---|
| `books` | id, reader_id, title, author, format, source_path, total_chars |
| `chapters` | id, book_id, seq, title, char_start, char_end, text |
| `paragraphs` | id, chapter_id, seq, char_start, char_end, text |
| `pronunciations` | book_id, surface, reading（联合主键） |
| `positions` | reader_id, book_id, chapter_seq, paragraph_seq（联合主键） |
| `voices` | id, name, reference_path, preset |
| `audio_files` | id, book_id, chapter_id, voice_id, path, duration, manifest(JSON), char_from, char_to |
| `variant_audio_files` | id, source_id, speed, path, duration, manifest |
| `jobs` | id, book_id, chapter_id, voice_id, priority, status, error |

- 段落级最小单位是 `paragraphs`，`char_start/char_end` 是**全书连续字符偏移**，端侧必须保持同一口径。
- 音频文件落盘：`data/audio/{uuid4}.ogg`（无 ffmpeg 时 `.wav`），临时分片 `data/audio/_tmp/{uuid4hex}/{00000..N}.wav`。
- 机器可读的字段契约见 `assets/manifest.schema.json`。

## 四、必须先修的 5 个现存缺陷

这 5 条会直接污染端侧重建结果，**在 P1 之前或之中修掉**（修好的版本见 `assets/text_pipeline.py`）：

1. **同章音频互相覆盖**：`synthesis.py:93` 每次生成前 `DELETE` 同一 chapter+voice 的全部旧行，窗口内分批生成会互相清掉，导致重复合成。
2. **段落时长是均分近似**：`part_duration / len(ids)`，一个片段覆盖多段时时间戳不精确。端侧若换带时间戳的引擎可做得更准，但**字段必须保持兼容**。
3. **超长单句不切分**：`split_for_synthesis`（`library.py:141`）按句末标点切句，单句本身 >180 字时不做二次硬切，会把超长句原样送进合成。
4. **发音词典只是字符串替换**：`apply_pronunciations`（`library.py:135`）无拼音转换、无多音字判定。端侧模型对专名容错更弱，这套不够用，需要升级为拼音级方案（见 `05-risks.md`）。
5. **同一 paragraph_id 在 manifest 里重复出现**：`synthesis.py:49-58` 对每个合成片段都 `append` 一次段落 id，一段被切成多片时同一 id 会重复进 `current_ids`，manifest 里就出现多条同 id 记录（时长被重复均分），播放端按 id 查只命中第一条，该段落的后半段不会被高亮、跳转也只落到前半段。修复方式是在 manifest 层按 paragraph_id 归并（start 取首次出现、duration 求和），见 `assets/text_pipeline.py` 的 `build_manifest`。

## 五、顺带发现但与本次重建无关的问题

- `should_split_chapter`（`library.py:160`）无调用方；CONTEXT.md 里的 **Logical Segment** 尚未落地。
- `REFILL_TRIGGER_CHARS` / `REFILL_BATCH_CHARS`（`config.py:16-17`）被 import 但未使用 —— ADR-0001 描述的「每前进 2 万字补 2 万字」目前等价于「窗口内缺失段落一次性入队」。
- `config.py:21` 的 `AUDIO_FORMAT` 常量未被引用，代码里硬编码 `.ogg`。
- `scheduler.py:39` 同优先级按 uuid 字符串排序，不是严格 FIFO。
