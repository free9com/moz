"""生成 P1 文本管线的固定测试用例（UTF-8 / LF）。

用例覆盖：
- sample_basic.txt          : 两章、多段落；验证段落切分与字符偏移
- sample_long_sentence.txt  : 单个 >180 字、无句末标点的超长句；验证硬切不丢字
- sample_dict.txt           : 含专名；验证发音词典「长词优先」与可回溯
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FIXTURE_DIR = ROOT / "app" / "src" / "test" / "resources" / "fixtures"


def write(name: str, text: str) -> None:
    FIXTURE_DIR.mkdir(parents=True, exist_ok=True)
    # 统一 LF，避免 Windows CRLF 造成字符偏移与 Python 参考实现不一致
    normalized = text.replace("\r\n", "\n").replace("\r", "\n")
    (FIXTURE_DIR / name).write_text(normalized, encoding="utf-8", newline="\n")
    print(f"wrote {name} ({len(normalized)} chars)")


BASIC = """第一章 初入江湖

山风掠过崖顶，卷起一层薄雾。少年握紧了手中的断剑，没有说话。

远处传来马蹄声，越来越近。他知道，该做决定了。

第二章 夜雨

雨下了整夜。客栈里只剩下最后一盏灯。

她推门进来，带着一身寒气。

“你终于来了。”他说。
"""

LONG_PHRASE = (
    "他沿着长街一直往前走街上的人来来往往却没有人注意到这个背着旧布包的少年"
    "每走过一块青石板都要停下来看一眼缝隙里长出的野草"
)
LONG_SENTENCE = "第一段没有句号的长句" + LONG_PHRASE * 4  # 无句末标点、> 180 字
LONG_SAMPLE = LONG_SENTENCE + "\n\n第二段是正常的一句话。\n"

DICT_SAMPLE = """重楼阁前，李璘独自站着。风把他的衣角吹起，像一面小小的旗。

重楼阁的灯火在雨里摇晃。李璘想起很多年前，也是这样的夜。

“李璘。”有人在身后叫他。
"""


if __name__ == "__main__":
    write("sample_basic.txt", BASIC)
    write("sample_long_sentence.txt", LONG_SAMPLE)
    write("sample_dict.txt", DICT_SAMPLE)
