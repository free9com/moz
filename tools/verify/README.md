# P1 文本管线校验工具

目标：证明端侧 Kotlin 文本管线与 PC 端权威实现（`rebuild/on-device-tts/assets/text_pipeline.py`）**逐段一致**。

## 1. 生成 fixed 用例与 golden

```powershell
python tools/verify/make_fixtures.py      # 写 app/src/test/resources/fixtures/*.txt
python tools/verify/generate_golden.py    # 写 app/src/test/resources/golden/*.json 与 all.compact.txt
```

`generate_golden.py` 直接 import 权威实现，产出：

- `*.json`：段落 offsets、合成片段、片段时长、manifest（供 JUnit 单测读取）
- `all.compact.txt`：无依赖的规范行格式（供无 Gradle 环境的 kotlinc 校验逐行 diff）

## 2. 用 Gradle/Android Studio 跑单测（推荐）

```powershell
./gradlew :app:testDebugUnitTest
```

覆盖：段落切分与偏移、切句聚合、超长句硬切、发音词典长词优先与可回溯、manifest 按 id 归并。

## 3. 没有 Android SDK 时：纯 Kotlin 本地校验

需要 JDK 17 + Kotlin 编译器 2.0.21（`kotlin-compiler-embeddable` 及其依赖）。
设 `$jdk` 为 JDK 目录、`$kc` 为放置 `kotlin-compiler-embeddable` / `kotlin-stdlib` /
`kotlin-script-runtime` / `kotlin-reflect` / `kotlin-daemon-embeddable` / `trove4j` /
`kotlinx-coroutines-core-jvm` / `annotations` 这些 jar 的目录。

编译校验入口（注意：必须把 `kotlin-stdlib` 放进**编译** classpath，用 `-no-stdlib` 抑制默认查找）：

```powershell
$cp = (Get-ChildItem $kc\*.jar | ForEach-Object FullName) -join ';'
$stdlib = (Resolve-Path "$kc\kotlin-stdlib-2.0.21.jar").Path
$srcs = @(Get-ChildItem app\src\main\java\com\readaloud\app\text\*.kt | ForEach-Object FullName) `
      + @((Resolve-Path tools\verify\GoldenCheck.kt).Path)

java -cp $cp org.jetbrains.kotlin.cli.jvm.K2JVMCompiler @srcs `
     -no-stdlib -no-reflect -classpath $stdlib -d tools\verify\out\goldencheck.jar
```

运行并与 Python golden 比对：

```powershell
java -cp "tools\verify\out\goldencheck.jar;$stdlib" GoldenCheckKt app\src\test\resources\fixtures `
     | Out-File -Encoding utf8 tools\verify\out\kotlin.compact.txt

$a = Get-Content app\src\test\resources\golden\all.compact.txt
$b = Get-Content tools\verify\out\kotlin.compact.txt
$diff = Compare-Object $a $b
if ($diff) { $diff } else { "MATCH" }
```

`MATCH` 即表示 Kotlin 管线的段落 / 片段 / manifest 与 PC 端权威实现完全一致。

> 本项目在开发机上用上述方式验证通过：3 个用例、31 行规范输出逐行一致；同时 JUnit 9 个测试类、45 个用例全部通过。
