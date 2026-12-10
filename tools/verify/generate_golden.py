"""用 PC 端权威实现（rebuild/on-device-tts/assets/text_pipeline.py）生成 golden。

golden 覆盖段落 offsets、合成片段、片段实测时长、manifest。
Kotlin 端（app/src/test/.../TextPipelineTest.kt）读取同一批用例与 golden 做逐段比对，
从而在「有 JDK 的机器」上验证端侧移植与 PC 端行为一致（P1 判据）。
"""
import base64
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "rebuild" / "on-device-tts" / "assets"
sys.path.insert(0, str(ASSETS))

import text_pipeline as tp  # noqa: E402

FIXTURE_DIR = ROOT / "app" / "src" / "test" / "resources" / "fixtures"
GOLDEN_DIR = ROOT / "app" / "src" / "test" / "resources" / "golden"

# 每个用例单独指定发音词典，sample_dict 用于验证「长词优先」
DICTIONARIES = {
    "sample_basic.txt": {},
    "sample_long_sentence.txt": {},
    "sample_dict.txt": {"重楼": "CHONGLOU", "重楼阁": "CHONGLOUGE", "李璘": "李林"},
}


def build_golden(name: str, dictionary: dict) -> dict:
    text = (FIXTURE_DIR / name).read_text(encoding="utf-8")
    paragraphs = tp.split_paragraphs(text, 0)
    pairs = [(f"p{i}", p.text) for i, p in enumerate(paragraphs)]
    pieces = tp.group_into_pieces(pairs, dictionary)

    # 片段实测时长用确定性公式代替真实合成：长度 / 8 秒
    durations = [round(len(piece.text) / 8.0, 6) for piece in pieces]
    manifest = tp.build_manifest(pieces, durations)

    return {
        "fixture": name,
        "dictionary": dictionary,
        "paragraphs": [
            {"index": i, "text": p.text, "char_start": p.char_start, "char_end": p.char_end}
            for i, p in enumerate(paragraphs)
        ],
        "pieces": [
            {"text": piece.text, "paragraph_ids": piece.paragraph_ids} for piece in pieces
        ],
        "durations": durations,
        "manifest": manifest,
    }


def compact_lines(name: str, golden: dict) -> list[str]:
    """无第三方依赖的规范行格式，供本机 kotlinc 校验脚本逐行比对。"""
    lines = [f"FIXTURE {name}"]
    for i, p in enumerate(golden["paragraphs"]):
        b = base64.b64encode(p["text"].encode("utf-8")).decode("ascii")
        lines.append(f"PARA {i} {p['char_start']} {p['char_end']} {b}")
    for i, piece in enumerate(golden["pieces"]):
        b = base64.b64encode(piece["text"].encode("utf-8")).decode("ascii")
        ids = ",".join(piece["paragraph_ids"])
        lines.append(f"PIECE {i} {b} {ids}")
    for i, m in enumerate(golden["manifest"]):
        lines.append(
            f"MANIFEST {i} {m['paragraph_id']} {m['start']:.3f} {m['duration']:.3f}"
        )
    return lines


def main() -> None:
    GOLDEN_DIR.mkdir(parents=True, exist_ok=True)
    all_lines: list[str] = []
    for name, dictionary in DICTIONARIES.items():
        golden = build_golden(name, dictionary)
        out = GOLDEN_DIR / f"{name}.json"
        out.write_text(
            json.dumps(golden, ensure_ascii=False, indent=2), encoding="utf-8", newline="\n"
        )
        all_lines.extend(compact_lines(name, golden))
        print(
            f"{name}: paragraphs={len(golden['paragraphs'])} "
            f"pieces={len(golden['pieces'])} manifest={len(golden['manifest'])} -> {out.name}"
        )

    compact = GOLDEN_DIR / "all.compact.txt"
    compact.write_text("\n".join(all_lines) + "\n", encoding="utf-8", newline="\n")
    print(f"compact -> {compact.name} ({len(all_lines)} lines)")


if __name__ == "__main__":
    main()
