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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import cherry.fsa.input.Settings;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.SettingsResolver;
import cherry.fsa.measure.DeepStack;
import cherry.fsa.measure.SourceText;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.StructureAnalyzer;
import cherry.fsa.report.Message;
import cherry.fsa.scan.ProjectScanner;
import cherry.fsa.scan.ScanResult;
import cherry.fsa.suggest.Candidate;
import cherry.fsa.suggest.CandidateFinder;
import cherry.fsa.suggest.Template;
import cherry.fsa.suggest.TriggerKind;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** エントリポイントの候補を拾って、定義のひな形を書く。 */
@Command(
        name = "suggest-entrypoints",
        mixinStandardHelpOptions = true,
        description = "アノテーションからエントリポイントの候補を拾い、エントリポイント定義のひな形（YAML）を出力します。")
final class SuggestEntrypointsCommand implements Callable<Integer> {

    @Option(
            names = "--project-root",
            paramLabel = "<path>",
            description = "解析するプロジェクトのルート（必須。設定ファイルの projectRoot でもよい）")
    private String projectRoot;

    @Option(
            names = "--output",
            paramLabel = "<path>",
            defaultValue = "entrypoints.yaml",
            description = "ひな形の出力先（既定：./entrypoints.yaml）。既にあれば上書きしない")
    private String output;

    @Option(names = "--config", paramLabel = "<path>", description = "設定ファイル（YAML / JSON）。引数が優先する")
    private String config;

    @Option(names = "--lang", paramLabel = "<lang>", description = "ターミナル表示の言語。ja か en（既定：ja）")
    private String lang;

    @Option(names = "--include-tests", description = "テストコード（src/test など）も対象にする")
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
            description = "外すパターン（くり返し指定できる。既定の **/build/**・**/target/** に足す）")
    private List<String> exclude;

    private final Console console;
    private final Environment environment;

    SuggestEntrypointsCommand(Console console, Environment environment) {
        this.console = console;
        this.environment = environment;
    }

    @Override
    public Integer call() throws Exception {
        Settings settings = SettingsResolver.resolve(
                        new SettingsResolver.Arguments()
                                .put(Key.PROJECT_ROOT, projectRoot)
                                .put(Key.CONFIG, config)
                                .put(Key.LANG, lang)
                                .put(Key.MODULES, modules)
                                .put(Key.EXCLUDE_MODULES, excludeModules)
                                .put(Key.EXCLUDE, exclude)
                                .includeTests(includeTests),
                        List.of(Key.PROJECT_ROOT),
                        environment.workingDirectory())
                .settings()
                .withDefaults(environment.workingDirectory());
        console.language(settings.language());
        Path file = outputFile();
        checkOutput(file);

        ScanResult scan = ProjectScanner.scan(new ProjectScanner.Request(
                settings.path(Key.PROJECT_ROOT),
                settings.strings(Key.MODULES),
                settings.strings(Key.EXCLUDE_MODULES),
                settings.strings(Key.EXCLUDE),
                settings.includeTests()));
        return DeepStack.call(() -> suggest(scan, file));
    }

    private int suggest(ScanResult scan, Path file) {
        Structure structure = StructureAnalyzer.analyze(
                scan.files().stream().map(SourceText::read).toList(), List.of());
        console.print(
                Message.SUGGEST_PROGRESS,
                structure.files().size(),
                structure.methods().size());
        List<Candidate> candidates = CandidateFinder.find(structure);
        write(file, Template.render(Environment.toolVersion(), candidates));

        if (candidates.isEmpty()) {
            console.print(Message.SUGGEST_NO_CANDIDATES);
        } else {
            console.print(
                    Message.SUGGEST_CANDIDATES,
                    count(candidates, TriggerKind.REQUEST_MAPPING),
                    count(candidates, TriggerKind.EVENT_LISTENER),
                    count(candidates, TriggerKind.SCHEDULED),
                    count(candidates, TriggerKind.RUNNER),
                    candidates.size());
        }
        if (structure.unparsedFileCount() > 0) {
            console.print(Message.SUGGEST_UNPARSED, structure.unparsedFileCount());
        }
        console.print(Message.SUGGEST_WROTE, DisplayText.quote(file.toString()));
        return FsaCommandLine.OK;
    }

    private static long count(List<Candidate> candidates, TriggerKind kind) {
        return candidates.stream().filter(c -> c.kind() == kind).count();
    }

    private Path outputFile() {
        try {
            if (!output.isEmpty()) {
                return environment.workingDirectory().resolve(output).toAbsolutePath().normalize();
            }
        } catch (InvalidPathException e) {
            // 下で誤りにする
        }
        throw new InputException(
                null,
                null,
                "--output",
                "--output のパス「" + DisplayText.quote(output) + "」が正しくありません。",
                "正しいパスを指定してください。");
    }

    /** 解析の後で書けないと分かるのを避けるため、先に確かめる。 */
    private static void checkOutput(Path file) {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            throw alreadyExists(file);
        }
        if (!Files.isDirectory(file.getParent())) {
            throw outputError(file, "出力先のディレクトリがありません。", "既にあるディレクトリの中のパスを --output に指定してください。");
        }
    }

    private static void write(Path file, String text) {
        try {
            Template.write(file, text);
        } catch (FileAlreadyExistsException e) {
            throw alreadyExists(file);
        } catch (IOException e) {
            throw outputError(
                    file,
                    "出力先に書き込めませんでした（" + e.getClass().getSimpleName() + "）。",
                    "出力先のディレクトリの権限と空き容量を確かめるか、別の --output を指定してください。");
        }
    }

    private static InputException alreadyExists(Path file) {
        return outputError(file, "出力先にファイルが既にあります（上書きしません）。", "別の --output を指定するか、既存のファイルを消してください。");
    }

    private static InputException outputError(Path file, String reason, String fix) {
        return new InputException(DisplayText.quote(file.toString()), null, "--output", reason, fix);
    }
}
