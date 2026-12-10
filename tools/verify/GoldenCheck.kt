import com.readaloud.app.text.TextPipeline
import java.io.File
import java.util.Base64
import java.util.Locale

/**
 * 本机（无 Gradle/Android SDK）校验用：用纯 Kotlin 文本管线重新计算，
 * 输出与 Python 权威实现同格式的规范行，交给 shell diff 比对。
 *
 * 编译（需 JDK + kotlinc）：把 text 包下所有 .kt 与 GoldenCheck.kt 一起编译，
 * 并把 kotlin-stdlib 放进编译 classpath（细节见 tools/verify/README.md）。
 * 运行：
 *   java -jar tools/verify/out/goldencheck.jar app/src/test/resources/fixtures \
 *       > tools/verify/out/kotlin.compact.txt
 * 比对：
 *   diff app/src/test/resources/golden/all.compact.txt tools/verify/out/kotlin.compact.txt
 */

private fun b64(text: String): String =
    Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

private fun fmt(value: Double): String = String.format(Locale.ROOT, "%.3f", value)

private fun round6(value: Double): Double = Math.round(value * 1_000_000.0) / 1_000_000.0

fun main(args: Array<String>) {
    val fixtureDir = File(if (args.isNotEmpty()) args[0] else "app/src/test/resources/fixtures")

    val cases: List<Pair<String, Map<String, String>>> = listOf(
        "sample_basic.txt" to emptyMap(),
        "sample_long_sentence.txt" to emptyMap(),
        "sample_dict.txt" to linkedMapOf(
            "重楼" to "CHONGLOU",
            "重楼阁" to "CHONGLOUGE",
            "李璘" to "李林",
        ),
    )

    val out = StringBuilder()
    for ((name, dictionary) in cases) {
        val text = File(fixtureDir, name).readText(Charsets.UTF_8)
        val paragraphs = TextPipeline.splitParagraphs(text, 0)
        val pairs = paragraphs.mapIndexed { i, p -> "p$i" to p.text }
        val pieces = TextPipeline.groupIntoPieces(pairs, dictionary)
        val durations = pieces.map { round6(it.text.length / 8.0) }
        val manifest = TextPipeline.buildManifest(pieces, durations)

        out.append("FIXTURE ").append(name).append('\n')
        paragraphs.forEachIndexed { i, p ->
            out.append("PARA ").append(i)
                .append(' ').append(p.charStart)
                .append(' ').append(p.charEnd)
                .append(' ').append(b64(p.text))
                .append('\n')
        }
        pieces.forEachIndexed { i, piece ->
            out.append("PIECE ").append(i)
                .append(' ').append(b64(piece.text))
                .append(' ').append(piece.paragraphIds.joinToString(","))
                .append('\n')
        }
        manifest.forEachIndexed { i, m ->
            out.append("MANIFEST ").append(i)
                .append(' ').append(m.paragraphId)
                .append(' ').append(fmt(m.start))
                .append(' ').append(fmt(m.duration))
                .append('\n')
        }
    }

    print(out)
}
