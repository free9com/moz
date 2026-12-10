package com.readaloud.app.text

/**
 * 发音词典（surface → reading）。
 *
 * 端侧模型对专名/多音字容错弱，所以词典应用必须**可回溯**：
 * P1 要求能打印出「替换前 → 替换后」的对照，让人工检查。
 *
 * 当前的替换规则与 PC 端一致：长 surface 优先、纯字符串替换。
 * 升级为拼音级方案（见 05-risks.md R6）是后续工作，接口保持不变。
 */
object PronunciationDictionary {

    data class Step(
        val surface: String,
        val reading: String,
        val replacedCount: Int,
        val beforeSample: String,
        val afterSample: String,
    )

    data class Trace(
        val original: String,
        val result: String,
        val steps: List<Step>,
    )

    /** 统一成不可变 map，保持调用方（仓库层）传入的顺序。 */
    fun normalize(pairs: List<Pair<String, String>>): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for ((surface, reading) in pairs) {
            val key = surface.trim()
            if (key.isEmpty()) continue
            map[key] = reading
        }
        return map
    }

    /** 逐条应用并记录替换次数与对照样本，用于「词典可回溯」验收。 */
    fun trace(text: String, dictionary: Map<String, String>): Trace {
        val steps = ArrayList<Step>()
        var current = text
        val ordered = dictionary.entries
            .filter { it.key.isNotEmpty() }
            .sortedByDescending { it.key.length }
        for ((surface, reading) in ordered) {
            val count = countOccurrences(current, surface)
            val before = current
            if (count > 0) {
                current = current.replace(surface, reading)
            }
            steps.add(
                Step(
                    surface = surface,
                    reading = reading,
                    replacedCount = count,
                    beforeSample = sampleAround(before, surface),
                    afterSample = sampleAround(current, reading),
                )
            )
        }
        return Trace(original = text, result = current, steps = steps)
    }

    private fun countOccurrences(text: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var index = text.indexOf(needle)
        while (index >= 0) {
            count++
            index = text.indexOf(needle, index + needle.length)
        }
        return count
    }

    private fun sampleAround(text: String, needle: String, radius: Int = 12): String {
        if (needle.isEmpty()) return text.take(radius * 2)
        val index = text.indexOf(needle)
        if (index < 0) return text.take(radius * 2)
        val start = (index - radius).coerceAtLeast(0)
        val end = (index + needle.length + radius).coerceAtMost(text.length)
        return text.substring(start, end)
    }
}
