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

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.graph.CallGraph;
import cherry.fsa.graph.CallGraphBuilder;
import cherry.fsa.graph.TypeUseCollector;
import cherry.fsa.input.EntrypointDefinition;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.input.Settings;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.SettingsResolver;
import cherry.fsa.measure.DeepStack;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.SourceText;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.StructureAnalyzer;
import cherry.fsa.measure.TypeUnit;
import cherry.fsa.reach.ReachResult;
import cherry.fsa.reach.ReachabilityAnalyzer;
import cherry.fsa.report.Message;
import cherry.fsa.run.IntermediateData;
import cherry.fsa.run.RunDirectory;
import cherry.fsa.run.RunInfo;
import cherry.fsa.scan.ProjectScanner;
import cherry.fsa.scan.ScanResult;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** ソースを解析して、機能別の規模を出力する。 */
@Command(
        name = "analyze",
        mixinStandardHelpOptions = true,
        description = "プロジェクトを解析し、機能別のコード規模を出力します。")
final class AnalyzeCommand implements Callable<Integer> {

    @Option(
            names = "--project-root",
            paramLabel = "<path>",
            description = "解析するプロジェクトのルート（必須。設定ファイルの projectRoot でもよい）")
    private String projectRoot;

    @Option(
            names = "--entrypoints",
            paramLabel = "<path>",
            description = "エントリポイント定義（YAML / JSON。必須。設定ファイルの entrypoints でもよい）")
    private String entrypoints;

    @Option(names = "--platform", paramLabel = "<path>", description = "基盤コード定義（YAML / JSON / CSV）")
    private String platform;

    @Option(names = "--config", paramLabel = "<path>", description = "設定ファイル（YAML / JSON）。引数が優先する")
    private String config;

    @Option(names = "--output-dir", paramLabel = "<path>", description = "出力先（既定：./fsa-out）")
    private String outputDir;

    @Option(
            names = "--format",
            paramLabel = "<formats>",
            description = "出力の形式。jsonl・json・csv・md のカンマ区切り（既定：jsonl,csv,md）")
    private String format;

    @Option(
            names = "--allocation",
            paramLabel = "<mode>",
            description = "按分方式。EQUAL_REACH か CALL_COUNT（既定：EQUAL_REACH）")
    private String allocation;

    @Option(names = "--ruleset-version", paramLabel = "<version>", description = "ルールのバージョン（既定：1.0）")
    private String rulesetVersion;

    @Option(names = "--lang", paramLabel = "<lang>", description = "レポートとターミナル表示の言語。ja か en（既定：ja）")
    private String lang;

    @Option(names = "--include-tests", description = "テストコード（src/test など）も数える")
    private boolean includeTests;

    @Option(
            names = "--module",
            paramLabel = "<module>",
            description = "対象のモジュール（くり返し指定できる。入れ子のモジュールを含む）")
    private List<String> modules;

    @Option(
            names = "--exclude-module",
            paramLabel = "<module>",
            description = "外すモジュール（くり返し指定できる。入れ子のモジュールを含む）")
    private List<String> excludeModules;

    @Option(
            names = "--exclude",
            paramLabel = "<glob>",
            description = "外すパターン（くり返し指定できる。ビルドの出力先の build・target は、書かなくても外す）")
    private List<String> exclude;

    @Option(
            names = "--classpath",
            paramLabel = "<paths>",
            description = "依存 JAR かそのディレクトリ（OS のパスの区切りで並べる。ディレクトリは直下の *.jar）")
    private List<String> classpath;

    @Option(names = "--verbose", description = "詳しいログを標準エラーに出す")
    private boolean verbose;

    private final Console console;
    private final Environment environment;

    AnalyzeCommand(Console console, Environment environment) {
        this.console = console;
        this.environment = environment;
    }

    @Override
    public Integer call() throws Exception {
        console.verbose(verbose);
        Instant startedAt = environment.clock().instant().truncatedTo(ChronoUnit.SECONDS);
        SettingsResolver.Resolved resolved = SettingsResolver.resolve(
                new SettingsResolver.Arguments()
                        .put(Key.PROJECT_ROOT, projectRoot)
                        .put(Key.ENTRYPOINTS, entrypoints)
                        .put(Key.PLATFORM, platform)
                        .put(Key.CONFIG, config)
                        .put(Key.OUTPUT_DIR, outputDir)
                        .put(Key.FORMAT, format)
                        .put(Key.ALLOCATION, allocation)
                        .put(Key.RULESET_VERSION, rulesetVersion)
                        .put(Key.LANG, lang)
                        .put(Key.MODULES, modules)
                        .put(Key.EXCLUDE_MODULES, excludeModules)
                        .put(Key.EXCLUDE, exclude)
                        .put(Key.CLASSPATH, classpath)
                        .includeTests(includeTests),
                List.of(Key.PROJECT_ROOT, Key.ENTRYPOINTS),
                environment.workingDirectory());
        Settings settings = resolved.settings().withDefaults(environment.workingDirectory());
        console.language(settings.language());
        for (Key key : Key.values()) {
            console.log(
                    getClass(),
                    "setting " + key.id() + " = " + settings.plainValue(key) + " ("
                            + settings.origin(key).id() + ")");
        }

        Definitions definitions = Definitions.read(settings.path(Key.ENTRYPOINTS), settings.path(Key.PLATFORM));
        List<String> excludes = new ArrayList<>(settings.strings(Key.EXCLUDE));
        excludes.addAll(definitions.entrypoints().excludes());
        ScanResult scan = ProjectScanner.scan(new ProjectScanner.Request(
                settings.path(Key.PROJECT_ROOT),
                settings.strings(Key.MODULES),
                settings.strings(Key.EXCLUDE_MODULES),
                excludes,
                settings.includeTests()));
        console.log(
                getClass(), "found " + scan.files().size() + " source files in modules " + scan.modules());

        Publisher publisher = new Publisher(
                console, RunDirectory.create(settings.path(Key.OUTPUT_DIR), startedAt, environment.random()));
        return publisher.keepOnFailure(() -> {
            List<Diagnostic> diagnostics = new ArrayList<>(resolved.diagnostics());
            diagnostics.addAll(scan.diagnostics());
            IntermediateData data = DeepStack.call(() -> analyze(settings, definitions, scan, diagnostics));
            RunInfo run = new RunInfo(
                    publisher.directory().runId(),
                    settings.rulesetVersion(),
                    Environment.toolVersion(),
                    startedAt,
                    null,
                    "analyze",
                    settings,
                    definitions.entrypoints().digest(),
                    definitions.entrypoints().excludes());
            int exitCode = publisher.publish(run, data);
            if (scan.isSingleModule()) {
                console.print(
                        scan.hasBuildDefinition()
                                ? Message.SINGLE_MODULE_NO_SUBMODULES
                                : Message.SINGLE_MODULE_NO_BUILD_DEFINITION);
            }
            return exitCode;
        });
    }

    private IntermediateData analyze(
            Settings settings, Definitions definitions, ScanResult scan, List<Diagnostic> diagnostics) {
        EntrypointDefinition entrypointDefinition = definitions.entrypoints();
        List<FeatureDefinition> features = entrypointDefinition.features();
        List<MethodSelector> selectors =
                features.stream().flatMap(f -> f.entrypoints().stream()).toList();
        Structure structure = StructureAnalyzer.analyze(
                scan.files().stream().map(SourceText::read).toList(), selectors);
        diagnostics.addAll(structure.diagnostics());
        console.print(
                Message.PROGRESS_MEASURE,
                structure.files().size(),
                structure.methods().size());

        CallGraph graph = CallGraphBuilder.build(structure, settings.classpath());
        diagnostics.addAll(graph.diagnostics());
        console.log(CallGraphBuilder.class, "external calls: " + graph.externalCallCount());
        ReachResult reach = ReachabilityAnalyzer.analyze(structure, graph, features);
        console.print(
                Message.PROGRESS_REACH, features.size(), graph.callSites().size());
        for (ReachResult.MissingEntrypoint missing : reach.missing()) {
            console.warn(Message.ENTRYPOINT_NOT_FOUND, missing.featureId(), missing.selector());
            diagnostics.add(Diagnostic.warning(
                    DiagnosticKind.ENTRYPOINT_NOT_FOUND,
                    null,
                    null,
                    "no method matches entrypoint " + DisplayText.quote(missing.selector().toString()) + " of "
                            + missing.featureId()));
        }
        diagnostics.forEach(diagnostic -> console.log(getClass(), diagnostic.toString()));
        return new IntermediateData(
                settings.rulesetVersion(),
                features,
                definitions.platformRules(),
                structure.files(),
                structure.types().stream().map(TypeUnit::toRecord).toList(),
                structure.methods().stream().map(MethodUnit::toRecord).toList(),
                TypeUseCollector.collect(structure),
                graph.callSites(),
                graph.unresolved(),
                reach.reaches(),
                List.copyOf(diagnostics));
    }
}
