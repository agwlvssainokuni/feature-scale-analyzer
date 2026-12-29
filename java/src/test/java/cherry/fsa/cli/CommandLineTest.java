/*
 * Copyright 2026 agwlvssainokuni
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package cherry.fsa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 見本のアプリ（samples/shop）を、引数の解釈から出力のファイルまで通して動かす。 */
class CommandLineTest {

    private static final Path SHOP = Path.of("samples/shop").toAbsolutePath();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-02T03:04:05.678Z"), ZoneOffset.UTC);
    private static final String FIX_ARGUMENTS =
            "  直し方：使い方を fsa <サブコマンド> --help で確かめてください（サブコマンドは analyze・suggest-entrypoints・report）。\n";

    @TempDir
    Path work;

    private final Random random = new Random(1);
    private String out;
    private String err;

    @BeforeEach
    void realPath() throws IOException {
        work = work.toRealPath();
    }

    private int run(String... args) {
        StringWriter outText = new StringWriter();
        StringWriter errText = new StringWriter();
        Console console = new Console(new PrintWriter(outText), new PrintWriter(errText));
        int code = new FsaCommandLine(console, new Environment(work, CLOCK, random)).run(args);
        // 画面には OS の改行で書くので、比べられるように LF にそろえる
        out = outText.toString().replace(System.lineSeparator(), "\n");
        err = errText.toString().replace(System.lineSeparator(), "\n");
        return code;
    }

    private int analyze(String... extra) {
        return run(Stream.concat(
                        Stream.of(
                                "analyze",
                                "--project-root",
                                SHOP.toString(),
                                "--entrypoints",
                                SHOP.resolve("entrypoints.yaml").toString(),
                                "--platform",
                                SHOP.resolve("platform.yaml").toString(),
                                "--output-dir",
                                "out"),
                        Stream.of(extra))
                .toArray(String[]::new));
    }

    /** 標準出力に書かれた、最後の実行のディレクトリ。 */
    private Path runDirectory() {
        String line = out.lines()
                .filter(l -> l.startsWith("要約：") || l.startsWith("Summary:"))
                .findFirst()
                .orElseThrow();
        return Path.of(line.substring(line.indexOf(work.toString())));
    }

    /** 相対パスごとの中身。実行 ID と場所は、比べられるように置き換える。 */
    private Map<String, String> contents(Path directory) throws IOException {
        Map<String, String> result = new TreeMap<>();
        try (Stream<Path> tree = Files.walk(directory)) {
            for (Path file : tree.filter(Files::isRegularFile).toList()) {
                String text =
                        Files.readString(file).replace(directory.getFileName().toString(), "<実行ID>");
                result.put(
                        directory.relativize(file).toString().replace(File.separator, "/"),
                        withName(withName(text, SHOP, "<shop>"), work, "<work>"));
            }
        }
        return result;
    }

    /** 場所を名前に置き換える。Windows の区切り（JSON の中では 2 つ続く）も / にそろえる。 */
    private static String withName(String text, Path place, String name) {
        return text.replace(place.toString().replace("\\", "\\\\"), name)
                .replace(place.toString(), name)
                .replaceAll(name + "\\\\{1,2}", name + "/");
    }

    private static String expected(String name) throws IOException {
        return Files.readString(Path.of("src/test/resources/expected", name))
                .replace("<版>", Environment.toolVersion());
    }

    @Nested
    class Analyze {

        @Test
        void 見本を計測して要約とファイルを書く() throws IOException {
            assertThat(analyze("--format", "jsonl,json,csv,md")).isZero();
            assertThat(err).isEmpty();
            Path directory = runDirectory();
            assertThat(directory.getFileName().toString()).matches("20260102T030405Z-[0-9a-f]{8}");
            assertThat(out).isEqualTo("""
                    規模計測が終わりました（ファイル 10 件、メソッド 22 件）
                    到達解析が終わりました（機能 3 件、呼び出し箇所 17 件）
                    按分と出力が終わりました（総量の整合 OK）
                    要約：総量の整合 OK、未解決の呼び出し 11 件、解析不可のファイル 1 件、出力先 %s
                    モジュール：ビルド定義（pom.xml・settings.gradle(.kts)）がないため、ルート直下を1つのモジュールとして扱いました。
                    """.formatted(directory));
            Map<String, String> files = contents(directory);
            assertThat(files.keySet()).containsExactlyInAnyOrder(
                    "intermediate/callsites.jsonl",
                    "intermediate/diagnostics.jsonl",
                    "intermediate/features.jsonl",
                    "intermediate/files.jsonl",
                    "intermediate/methods.jsonl",
                    "intermediate/platform-rules.jsonl",
                    "intermediate/reach.jsonl",
                    "intermediate/run.json",
                    "intermediate/type-uses.jsonl",
                    "intermediate/types.jsonl",
                    "intermediate/unresolved.jsonl",
                    "report.md",
                    "result/buckets.csv",
                    "result/buckets.jsonl",
                    "result/features.csv",
                    "result/features.jsonl",
                    "result/reconciliation.json",
                    "result/result.json",
                    "result/shares.csv",
                    "result/shares.jsonl");
            assertThat(files.get("report.md")).isEqualTo(expected("shop-report.md"));
            assertThat(files.get("result/features.csv")).isEqualTo(expected("shop-features.csv"));
            assertThat(files.get("intermediate/run.json")).isEqualTo(expected("shop-run.json"));
        }

        @Test
        void 全体総量はソースの行数と等しい() throws IOException {
            analyze();
            long lines = 0;
            try (Stream<Path> tree = Files.walk(SHOP)) {
                for (Path file :
                        tree.filter(p -> p.toString().endsWith(".java")).toList()) {
                    lines += Files.readAllLines(file).size();
                }
            }
            String json = Files.readString(runDirectory().resolve("result/reconciliation.json"));
            assertThat(json).contains("\"code\" : 138", "\"comment\" : 9", "\"blank\" : 44");
            assertThat(lines).isEqualTo(138 + 9 + 44);
        }

        @Test
        void 選んだ形式だけを英語で書く() throws IOException {
            assertThat(analyze("--format", "md", "--lang", "en")).isZero();
            assertThat(out).startsWith("Size measurement finished").contains("\nSummary: ");
            Map<String, String> files = contents(runDirectory());
            assertThat(files.keySet().stream().filter(name -> !name.startsWith("intermediate")))
                    .containsExactly("report.md", "result/reconciliation.json");
            assertThat(files.get("report.md")).startsWith("# Code size by feature\n").doesNotContainPattern("[ぁ-んァ-ン]");
        }

        @Test
        void 同じ入力なら同じ結果になる() throws IOException {
            analyze();
            Map<String, String> first = contents(runDirectory());
            analyze();
            assertThat(contents(runDirectory())).isEqualTo(first);
        }

        @Test
        void 定義のexcludesで外したファイルは数えない() throws IOException {
            Path definition = Files.writeString(
                    work.resolve("e.yaml"),
                    Files.readString(SHOP.resolve("entrypoints.yaml")) + "excludes: ['**/Broken.java']\n");
            analyze("--entrypoints", definition.toString());
            assertThat(err).contains("--entrypoints");
            assertThat(run(
                            "analyze",
                            "--project-root",
                            SHOP.toString(),
                            "--entrypoints",
                            definition.toString()))
                    .isZero();
            assertThat(out).contains("（ファイル 9 件、").contains("解析不可のファイル 0 件");
            assertThat(Files.readString(runDirectory().resolve("report.md"))).contains("`**/Broken.java`");
        }

        @Test
        void 見つからない起点は警告して続ける() throws IOException {
            Path definition = Files.writeString(work.resolve("e.yaml"), """
                    features:
                      - featureId: A
                        entrypoints: [method: com.example.shop.stock.StockService#replenish]
                      - featureId: B
                        entrypoints: [method: com.example.shop.stock.StockService#gone]
                    """);
            assertThat(run(
                            "analyze",
                            "--project-root",
                            SHOP.toString(),
                            "--entrypoints",
                            definition.toString()))
                    .isZero();
            assertThat(err)
                    .startsWith("警告：機能 B の起点 com.example.shop.stock.StockService#gone に当てはまるメソッドがありません")
                    .hasLineCount(1);
            assertThat(Files.readString(runDirectory().resolve("intermediate/diagnostics.jsonl")))
                    .contains("\"ENTRYPOINT_NOT_FOUND\"");
        }

        @Test
        void 入力の誤りは集めて示し実行のディレクトリを作らない() throws IOException {
            Path definition = Files.writeString(work.resolve("e.yaml"), "features: [{featureId: 'x y'}]\n");
            Path platform = Files.writeString(work.resolve("p.csv"), "a,b\n");
            assertThat(run(
                            "analyze",
                            "--project-root",
                            SHOP.toString(),
                            "--entrypoints",
                            definition.toString(),
                            "--platform",
                            platform.toString()))
                    .isEqualTo(1);
            assertThat(out).isEmpty();
            assertThat(err)
                    .contains("入力の誤り：", "  ファイル：" + definition, "  ファイル：" + platform, "  行：1", "  直し方：");
            assertThat(work.resolve("fsa-out")).doesNotExist();
        }

        @Test
        void 設定ファイルだけで動かせる() throws IOException {
            Path config = Files.writeString(work.resolve("fsa.yaml"), """
                    projectRoot: %s
                    entrypoints: %s
                    outputDir: result
                    allocation: CALL_COUNT
                    """.formatted(SHOP, SHOP.resolve("entrypoints.yaml")));
            assertThat(run("analyze", "--config", config.toString())).isZero();
            assertThat(runDirectory().getParent()).isEqualTo(work.resolve("result"));
            assertThat(Files.readString(runDirectory().resolve("report.md"))).contains("- 按分方式：CALL_COUNT");
        }

        @Test
        void 詳しいログは標準エラーに出す() {
            assertThat(analyze("--verbose")).isZero();
            assertThat(err)
                    .contains("DEBUG cherry.fsa.cli.AnalyzeCommand - setting projectRoot = " + SHOP + " (argument)")
                    .contains("external calls: ")
                    .contains("CALL_UNRESOLVED")
                    .contains("created run directory ");
        }
    }

    @Nested
    class Report {

        private Path source;

        @BeforeEach
        void analyzeFirst() {
            assertThat(analyze("--format", "jsonl,json,csv,md")).isZero();
            source = runDirectory();
        }

        private int report(String... extra) {
            return run(Stream.concat(Stream.of("report", "--run-dir", source.toString()), Stream.of(extra))
                    .toArray(String[]::new));
        }

        @Test
        void 何も変えなければ同じ結果になる() throws IOException {
            assertThat(report()).isZero();
            assertThat(out).startsWith("按分と出力が終わりました（総量の整合 OK）\n要約：").hasLineCount(2);
            assertThat(runDirectory()).isNotEqualTo(source).hasParent(source.getParent());
            Map<String, String> before = contents(source);
            Map<String, String> after = contents(runDirectory());
            assertThat(after.keySet()).isEqualTo(before.keySet());
            for (String name : before.keySet()) {
                if (!name.equals("report.md") && !name.equals("intermediate/run.json")) {
                    assertThat(after.get(name)).as(name).isEqualTo(before.get(name));
                }
            }
            assertThat(after.get("report.md"))
                    .contains("- 元の実行ID：" + source.getFileName())
                    .contains("| projectRoot | <shop> | sourceRun |", "| outputDir | <work>/out | sourceRun |");
        }

        @Test
        void 按分方式を変えてやり直すとanalyzeと同じ値になる() throws IOException {
            assertThat(report("--allocation", "CALL_COUNT")).isZero();
            Map<String, String> again = contents(runDirectory());
            analyze("--allocation", "CALL_COUNT", "--format", "jsonl,json,csv,md");
            Map<String, String> direct = contents(runDirectory());
            assertThat(again.get("result/result.json")).isEqualTo(direct.get("result/result.json"));
            assertThat(again.get("intermediate/diagnostics.jsonl"))
                    .isEqualTo(direct.get("intermediate/diagnostics.jsonl"));
        }

        @Test
        void やり直した実行からもやり直せる() {
            assertThat(report("--allocation", "CALL_COUNT", "--ruleset-version", "2.0")).isZero();
            source = runDirectory();
            assertThat(report("--allocation", "EQUAL_REACH")).isZero();
        }

        @Test
        void 基盤コード定義を差し替えられる() throws IOException {
            Path platform = Files.writeString(work.resolve("p.csv"), """
                    id,granularity,matchBy,pattern
                    all,FILE,GLOB,**
                    """);
            assertThat(report("--platform", platform.toString())).isZero();
            assertThat(contents(runDirectory()).get("result/features.csv"))
                    .contains(",ORDER_PLACE,0,0,0,0.00,0.00,0.00,");
        }

        @Test
        void 別のエントリポイント定義は受け付けない() throws IOException {
            assertThat(report("--entrypoints", SHOP.resolve("entrypoints.yaml").toString()))
                    .isZero();
            Path other = Files.writeString(
                    work.resolve("e.yaml"),
                    Files.readString(SHOP.resolve("entrypoints.yaml")).replace("ORDER_FIND", "ORDER_VIEW"));
            assertThat(report("--entrypoints", other.toString())).isEqualTo(1);
            assertThat(err).startsWith("入力の誤り：エントリポイント定義が、中間データを作ったときの定義と違います。");
        }

        @Test
        void 書き換えられた中間データは誤りにする() throws IOException {
            Path files = source.resolve("intermediate/files.jsonl");
            Files.writeString(files, Files.readString(files).replaceFirst("\"code\":[0-9]+", "\"code\":999"));
            assertThat(report()).isEqualTo(1);
            assertThat(err).contains("  ファイル：" + files, "  行：1");
        }

        @Test
        void 実行のディレクトリでなければ誤りにする() {
            assertThat(run("report", "--run-dir", "nowhere")).isEqualTo(1);
            assertThat(err).contains("実行のディレクトリがありません。");
            assertThat(run("report", "--run-dir", ".")).isEqualTo(1);
            assertThat(err).contains("run.json がありません。");
            assertThat(run("report", "--run-dir", "")).isEqualTo(1);
            assertThat(err).contains("--run-dir のパス「」が正しくありません。");
        }
    }

    @Nested
    class Suggest {

        @Test
        void ひな形を書きそのまま解析に使える() throws IOException {
            assertThat(run("suggest-entrypoints", "--project-root", SHOP.toString()))
                    .isZero();
            Path file = work.resolve("entrypoints.yaml");
            assertThat(out).isEqualTo("""
                    構造の解析が終わりました（ファイル 10 件、メソッド 22 件）
                    候補：リクエストマッピング 2 件、イベントリスナー 0 件、定期実行 1 件、CommandLineRunner・ApplicationRunner 0 件（合計 3 件）
                    解析できなかったファイルが 1 件あります（そのファイルの候補は拾えません）。
                    ひな形を書きました：%s（機能 ID と説明は仮の値です。直してから analyze に渡してください）
                    """.formatted(file));
            assertThat(file).content().contains("description: \"GET /orders/{id}\"");
            assertThat(run("analyze", "--project-root", SHOP.toString(), "--entrypoints", file.toString()))
                    .isZero();

            assertThat(run("suggest-entrypoints", "--project-root", SHOP.toString()))
                    .isEqualTo(1);
            assertThat(err).contains("入力の誤り：出力先にファイルが既にあります（上書きしません）。", "  項目：--output");
        }

        @Test
        void 出力先のディレクトリがなければ解析の前に誤りにする() {
            assertThat(run("suggest-entrypoints", "--project-root", SHOP.toString(), "--output", "no/e.yaml"))
                    .isEqualTo(1);
            assertThat(out).isEmpty();
            assertThat(err).contains("出力先のディレクトリがありません。");
        }
    }

    @Nested
    class Arguments {

        @Test
        void 引数の誤りは理由と直し方を示す() {
            Map<List<String>, String> cases = Map.of(
                    List.of(), "サブコマンドがありません。使えるサブコマンドは",
                    List.of("foo"), "知らないサブコマンドです：foo。使えるサブコマンドは",
                    List.of("analyze", "--bogus", "x"), "知らない引数です：--bogus x\n",
                    List.of("analyze", "extra"), "知らない引数です：extra\n",
                    List.of("report"), "必須の引数がありません：--run-dir\n",
                    List.of("analyze", "--format"), "必須の引数がありません：--format\n",
                    List.of("analyze", "--lang", "ja", "--lang", "en"), "引数に誤りがあります：");
            cases.forEach((args, message) -> {
                assertThat(run(args.toArray(String[]::new))).as("%s", args).isEqualTo(1);
                assertThat(out).isEmpty();
                assertThat(err).startsWith(message).endsWith(FIX_ARGUMENTS).hasLineCount(2);
            });
        }

        @Test
        void 必須の設定がなければ引数と設定ファイルの両方の書き方を示す() {
            assertThat(run("analyze")).isEqualTo(1);
            assertThat(err)
                    .contains(
                            "引数に --project-root <対象ルート> を付けるか、設定ファイルに projectRoot: <対象ルート> を書いてください。",
                            "引数に --entrypoints <エントリポイント定義> を付けるか、設定ファイルに entrypoints: <エントリポイント定義> を書いてください。");
        }

        @Test
        void 使い方と版は標準出力に出す() {
            assertThat(run("--version")).isZero();
            assertThat(out).isEqualTo("fsa " + Environment.toolVersion() + "\n");
            assertThat(run("report", "--version")).isZero();
            assertThat(out).startsWith("fsa ");
            assertThat(run("--help")).isZero();
            assertThat(out).contains("analyze", "suggest-entrypoints", "report");
            assertThat(run("analyze", "--help")).isZero();
            assertThat(out).contains("--exclude-module=<module>");
            assertThat(err).isEmpty();
        }

        @Test
        void アットマークで始まる値はファイルとして開かない() throws IOException {
            Path file = Files.writeString(work.resolve("args"), "--version");
            assertThat(run("@" + file)).isEqualTo(1);
            assertThat(err).startsWith("知らないサブコマンドです：@");
        }
    }
}
