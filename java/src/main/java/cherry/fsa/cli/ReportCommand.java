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

import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import cherry.fsa.input.Settings;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.SettingsResolver;
import cherry.fsa.run.IntermediateData;
import cherry.fsa.run.IntermediateReader;
import cherry.fsa.run.RunDirectory;
import cherry.fsa.run.RunInfo;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** 保存済みの中間データから、按分と出力だけをやり直す。 */
@Command(
        name = "report",
        mixinStandardHelpOptions = true,
        description = "保存済みの中間データから、按分と出力だけをやり直します（ソースは読み直しません）。")
final class ReportCommand implements Callable<Integer> {

    @Option(
            names = "--run-dir",
            required = true,
            paramLabel = "<path>",
            description = "元の実行のディレクトリ（analyze が作った <出力先>/<実行ID>。必須）")
    private String runDir;

    @Option(
            names = "--entrypoints",
            paramLabel = "<path>",
            description = "エントリポイント定義（渡すときは、解析したときの定義と中身が同じであること）")
    private String entrypoints;

    @Option(names = "--platform", paramLabel = "<path>", description = "基盤コード定義（既定：元の実行で使ったもの）")
    private String platform;

    @Option(names = "--config", paramLabel = "<path>", description = "設定ファイル（YAML / JSON）。引数が優先する")
    private String config;

    @Option(names = "--output-dir", paramLabel = "<path>", description = "出力先（既定：--run-dir の親のディレクトリ）")
    private String outputDir;

    @Option(
            names = "--format",
            paramLabel = "<formats>",
            description = "出力の形式。jsonl・json・csv・md のカンマ区切り（既定：元の実行の値）")
    private String format;

    @Option(
            names = "--allocation",
            paramLabel = "<mode>",
            description = "按分方式。EQUAL_REACH か CALL_COUNT（既定：元の実行の値）")
    private String allocation;

    @Option(names = "--ruleset-version", paramLabel = "<version>", description = "ルールのバージョン（既定：元の実行の値）")
    private String rulesetVersion;

    @Option(names = "--lang", paramLabel = "<lang>", description = "レポートとターミナル表示の言語。ja か en（既定：元の実行の値）")
    private String lang;

    @Option(names = "--verbose", description = "詳しいログを標準エラーに出す")
    private boolean verbose;

    private final Console console;
    private final Environment environment;

    ReportCommand(Console console, Environment environment) {
        this.console = console;
        this.environment = environment;
    }

    @Override
    public Integer call() throws Exception {
        console.verbose(verbose);
        Instant startedAt = environment.clock().instant().truncatedTo(ChronoUnit.SECONDS);
        Settings settings = SettingsResolver.resolve(
                        new SettingsResolver.Arguments()
                                .put(Key.ENTRYPOINTS, entrypoints)
                                .put(Key.PLATFORM, platform)
                                .put(Key.CONFIG, config)
                                .put(Key.OUTPUT_DIR, outputDir)
                                .put(Key.FORMAT, format)
                                .put(Key.ALLOCATION, allocation)
                                .put(Key.RULESET_VERSION, rulesetVersion)
                                .put(Key.LANG, lang),
                        List.of(),
                        environment.workingDirectory())
                .settings();
        Path runDirectory = runDirectory();
        IntermediateReader.SourceRun source = IntermediateReader.read(runDirectory);
        Path platformFile = settings.path(Key.PLATFORM);
        Definitions definitions = Definitions.read(settings.path(Key.ENTRYPOINTS), platformFile);
        checkDigest(settings, definitions, source.run());

        settings.inherit(source.run().settings(), runDirectory.getParent());
        console.language(settings.language());
        Publisher publisher = new Publisher(
                console, RunDirectory.create(settings.path(Key.OUTPUT_DIR), startedAt, environment.random()));
        return publisher.keepOnFailure(() -> {
            RunInfo run = new RunInfo(
                    publisher.directory().runId(),
                    settings.rulesetVersion(),
                    Environment.toolVersion(),
                    startedAt,
                    source.run().runId(),
                    "report",
                    settings,
                    source.run().entrypointDefinitionDigest(),
                    source.run().definitionExcludes());
            IntermediateData measured = source.data();
            return publisher.publish(
                    run,
                    new IntermediateData(
                            measured.rulesetVersion(),
                            measured.features(),
                            platformFile == null ? measured.platformRules() : definitions.platformRules(),
                            measured.files(),
                            measured.types(),
                            measured.methods(),
                            measured.typeUses(),
                            measured.callSites(),
                            measured.unresolved(),
                            measured.reaches(),
                            // 按分の段階の診断は、この実行のものを後で足す
                            measured.diagnostics().stream()
                                    .filter(d -> d.kind() != DiagnosticKind.EQUAL_SPLIT_FALLBACK)
                                    .toList()));
        });
    }

    private Path runDirectory() {
        try {
            if (!runDir.isEmpty()) {
                return environment.workingDirectory().resolve(runDir).toAbsolutePath().normalize();
            }
        } catch (InvalidPathException e) {
            // 下で誤りにする
        }
        throw new InputException(
                null,
                null,
                "--run-dir",
                "--run-dir のパス「" + DisplayText.quote(runDir) + "」が正しくありません。",
                "analyze で作った実行のディレクトリを指定してください。");
    }

    /** 起点を変えると到達解析からのやり直しになるので、別の定義は受け付けない。 */
    private static void checkDigest(Settings settings, Definitions definitions, RunInfo source) {
        if (definitions.entrypoints() != null
                && !definitions.entrypoints().digest().equals(source.entrypointDefinitionDigest())) {
            throw new InputException(
                    DisplayText.quote(settings.path(Key.ENTRYPOINTS).toString()),
                    null,
                    null,
                    "エントリポイント定義が、中間データを作ったときの定義と違います。",
                    "エントリポイント定義を変えたときは、analyze を実行し直してください。");
        }
    }
}
