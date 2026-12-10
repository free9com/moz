"""引擎无关的文本处理纯函数快照 —— 供端侧重建直接移植。

来源与差异（每条都对应仓库里的权威实现，迁移后以本文件为准）：

| 函数 | 权威实现 | 本文件的差异 |
|---|---|---|
| `split_paragraphs` | `server/parsers/types.py:28` | 无差异，逻辑照搬 |
| `apply_pronunciations` | `server/services/library.py:135` | 保持「长词优先」替换顺序 |
| `split_for_synthesis` | `server/services/library.py:141` | **修复**：单句 > limit 时硬切（PC 端会原样送进合成） |
| `group_into_pieces` | `server/services/synthesis.py:49-58` | **修复**：聚合片段内去重 paragraph_id |
| `build_manifest` | `server/services/synthesis.py:81-90` | 抽出为独立函数，入参改成「各片段实测时长」；**修复**：按 paragraph_id 归并，start 取首次出现、duration 求和 |

移植到 Kotlin / Swift / TypeScript 时保持以下不变量，否则端侧与 PC 端产物无法互相对齐：

1. 段落是**最小朗读单位**，manifest 精确到段落（依据 `docs/adr/0004`）。
2. `char_start` / `char_end` 是**全书连续字符偏移**，切分与聚合都不得改动原文顺序。
3. manifest 的 `start` / `duration` 单位为秒、保留 3 位小数。
"""

import re
from dataclasses import dataclass, field
from typing import Iterable

MAX_SEGMENT_CHARS = 180
SENTENCE_END = r"(?<=[。！？!?；;])"


@dataclass
class Paragraph:
    text: str
    char_start: int
    char_end: int


@dataclass
class Piece:
    """一个合成片段：≤180 字的文本 + 它覆盖的段落 id 列表。"""

    text: str
    paragraph_ids: list[str] = field(default_factory=list)


def split_paragraphs(text: str, base_offset: int = 0) -> list[Paragraph]:
    """按空行或段首缩进行切分段落，并记录全书连续字符偏移。

    中文小说 TXT 常以段首全角缩进、段间单换行排版（段间无空行）；
    只认空行会把整章切成一段，阅读页便无法单段选定。
    空白用显式字符类而非 \\s，确保与 Kotlin 移植逐字符一致。
    """
    result: list[Paragraph] = []
    pattern = re.compile(r"\n[ \t\r]*\n|\n(?=[　\t]| {2,})")
    pos = 0
    for match in pattern.finditer(text):
        _append_paragraph(result, text[pos : match.start()], base_offset + pos)
        pos = match.end()
    _append_paragraph(result, text[pos:], base_offset + pos)
    return result


def _append_paragraph(result: list[Paragraph], block: str, block_start: int) -> None:
    if not block.strip():
        return
    lead = len(block) - len(block.lstrip())
    tail = len(block.rstrip())
    result.append(Paragraph(block[lead:tail], block_start + lead, block_start + tail))


def apply_pronunciations(text: str, dictionary: dict[str, str]) -> str:
    """按发音词典替换文本。长 surface 优先替换，避免短词先吃掉长词。"""
    for surface, reading in sorted(dictionary.items(), key=lambda item: -len(item[0])):
        text = text.replace(surface, reading)
    return text


def split_for_synthesis(text: str, limit: int = MAX_SEGMENT_CHARS) -> list[str]:
    """按句末标点切句并聚合成 ≤ limit 字的片段；超长单句做硬切。"""
    if len(text) <= limit:
        return [text]
    pieces: list[str] = []
    current: list[str] = []
    length = 0
    for sentence in re.split(SENTENCE_END, text):
        if not sentence:
            continue
        if len(sentence) > limit:
            # 先把已积累的片段收尾，再硬切这句（PC 端缺失这一步）
            if current:
                pieces.append("".join(current))
                current, length = [], 0
            pieces.extend(_hard_split(sentence, limit))
            continue
        if length + len(sentence) > limit and current:
            pieces.append("".join(current))
            current, length = [], 0
        current.append(sentence)
        length += len(sentence)
    if current:
        pieces.append("".join(current))
    return pieces


def _hard_split(sentence: str, limit: int) -> list[str]:
    """无句末标点的超长句按字符硬切，保证不丢字。"""
    return [sentence[i : i + limit] for i in range(0, len(sentence), limit)]


def group_into_pieces(
    paragraphs: Iterable[tuple[str, str]],
    dictionary: dict[str, str],
    limit: int = MAX_SEGMENT_CHARS,
) -> list[Piece]:
    """把段落序列聚合成合成片段。

    `paragraphs` 是 (paragraph_id, text) 的有序序列。
    一个片段可能覆盖多个段落（manifest 会把该片段时长均分给它们）。
    """
    pieces: list[Piece] = []
    current_text = ""
    current_ids: list[str] = []
    for paragraph_id, raw_text in paragraphs:
        text = apply_pronunciations(raw_text, dictionary)
        for part in split_for_synthesis(text, limit):
            if current_text and len(current_text) + len(part) > limit:
                pieces.append(Piece(current_text, current_ids))
                current_text, current_ids = "", []
            current_text += part
            if paragraph_id not in current_ids:
                current_ids.append(paragraph_id)
    if current_text:
        pieces.append(Piece(current_text, current_ids))
    return pieces


def build_manifest(pieces: list[Piece], durations: list[float]) -> list[dict]:
    """按各片段实测时长生成段落级 manifest。

    时长分配规则与 PC 端一致：片段时长按它覆盖的段落数均分，逐段累加得到 start。
    `durations[i]` 是第 i 个片段的实测时长（秒）。

    与 PC 端的差异（修复）：PC 端按片段逐条写 manifest，一个段落被切成多个片段时
    同一 paragraph_id 会写出多条记录 —— 播放端按 id 查只命中第一条，该段落的后半段
    不会被高亮，跳转也只落到前半段。这里按 paragraph_id 归并：
    start 取首次出现的位置，duration 为各片段分摊时长之和。
    """
    if len(pieces) != len(durations):
        raise ValueError("pieces 与 durations 数量不一致")
    order: list[str] = []
    merged: dict[str, dict] = {}
    elapsed = 0.0
    for piece, part_duration in zip(pieces, durations):
        per_paragraph = part_duration / len(piece.paragraph_ids)
        for paragraph_id in piece.paragraph_ids:
            if paragraph_id not in merged:
                order.append(paragraph_id)
                merged[paragraph_id] = {"paragraph_id": paragraph_id, "start": elapsed, "duration": 0.0}
            merged[paragraph_id]["duration"] += per_paragraph
            elapsed += per_paragraph
    manifest = []
    for paragraph_id in order:
        entry = merged[paragraph_id]
        manifest.append(
            {
                "paragraph_id": paragraph_id,
                "start": round(entry["start"], 3),
                "duration": round(entry["duration"], 3),
            }
        )
    return manifest
