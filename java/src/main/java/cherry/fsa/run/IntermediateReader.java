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

package cherry.fsa.run;

import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.ImplicitRole;
import cherry.fsa.core.InputException;
import cherry.fsa.core.InputProblem;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ReachKind;
import cherry.fsa.core.Severity;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.TypeUse;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.input.DocNode;
import cherry.fsa.input.DocumentParser;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.input.Format;
import cherry.fsa.input.InputText;
import cherry.fsa.input.Language;
import cherry.fsa.input.PlatformRule;
import cherry.fsa.input.PlatformRule.MatchBy;
import cherry.fsa.input.PlatformRuleReader;
import cherry.fsa.input.Problems;
import cherry.fsa.input.Settings;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.Settings.Origin;
import cherry.fsa.run.RowReader.BadRowException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 保存した中間データを読む。人が書き換えたかもしれない入力として、形と値どうしの関係を確かめる。
 *
 * <p>開くのは決まった名前のファイルだけで、中間データに書かれたパスは値として持つだけにする。
 */
public final class IntermediateReader {

    private static final String FIX = "analyze を実行し直して中間データを作り直し、その実行のディレクトリを --run-dir に指定してください。";

    /** これだけ見つけたら、そのファイルを読むのをやめる。 */
    private static final int MAX_PROBLEMS_PER_FILE = 100;

    /** 読んだ実行。 */
    public record SourceRun(RunInfo run, IntermediateData data) {}

    private final Path directory;
    private final List<InputProblem> problems = new ArrayList<>();
    /** 同じ文字列を 1 つにまとめて、メモリを節約する。 */
    private final Map<String, MethodSignature> signatures = new HashMap<>();
    /** 計測したときのルールのバージョン。どの行にも同じ値がある。 */
    private String rulesetVersion;

    private IntermediateReader(Path runDirectory) {
        this.directory = runDirectory.resolve("intermediate");
    }

    /** @throws InputException 読めないか、正しくないとき */
    public static SourceRun read(Path runDirectory) {
        if (!Files.isDirectory(runDirectory)) {
            throw new InputException(
                    DisplayText.quote(runDirectory.toString()),
                    null,
                    "--run-dir",
                    "実行のディレクトリがありません。",
                    "analyze が作った <出力先>/<実行 ID> のディレクトリを指定してください。");
        }
        return new IntermediateReader(runDirectory).read();
    }

    private SourceRun read() {
        RunInfo run = run();
        List<FeatureDefinition> features = lines("features.jsonl", this::feature, FeatureDefinition::featureId);
        String measuredVersion = rulesetVersion == null ? run.rulesetVersion() : rulesetVersion;
        List<PlatformRule> rules = lines("platform-rules.jsonl", this::platformRule, PlatformRule::ruleId);

        Map<String, LineCounts> inMethodByFile = new HashMap<>();
        Map<String, Integer> lineByFile = new HashMap<>();
        List<FileMeasure> files = lines("files.jsonl", row -> file(row, lineByFile), FileMeasure::relativePath);
        List<TypeRecord> types = lines("types.jsonl", this::type, null);
        List<MethodRecord> methods =
                lines("methods.jsonl", row -> method(row, lineByFile, inMethodByFile), MethodRecord::signature);
        List<TypeUse> typeUses = lines("type-uses.jsonl", row -> typeUse(row, lineByFile), use -> use);
        List<CallSite> callSites = lines("callsites.jsonl", this::callSite, null);
        List<UnresolvedCall> unresolved = lines("unresolved.jsonl", this::unresolved, null);
        Set<String> featureIds = new HashSet<>();
        features.forEach(feature -> featureIds.add(feature.featureId()));
        List<Reach> reaches = lines(
                "reach.jsonl", row -> reach(row, featureIds), reach -> List.of(reach.featureId(), reach.signature()));
        List<Diagnostic> diagnostics = lines("diagnostics.jsonl", this::diagnostic, null);

        if (problems.isEmpty()) {
            checkInMethod(files, inMethodByFile, lineByFile);
        }
        if (!problems.isEmpty()) {
            throw new InputException(problems);
        }
        return new SourceRun(
                run,
                new IntermediateData(
                        measuredVersion,
                        features,
                        rules,
                        files,
                        types,
                        methods,
                        typeUses,
                        callSites,
                        unresolved,
                        reaches,
                        diagnostics));
    }

    /** ほかの誤りがあるときは確かめない。1 つの誤りから連鎖して出るため。 */
    private void checkInMethod(
            List<FileMeasure> files, Map<String, LineCounts> inMethodByFile, Map<String, Integer> lineByFile) {
        Problems found = new Problems(directory.resolve("files.jsonl"));
        for (FileMeasure file : files) {
            if (!file.inMethod().equals(inMethodByFile.getOrDefault(file.relativePath(), LineCounts.ZERO))) {
                found.add(
                        lineByFile.get(file.relativePath()),
                        "inMethod",
                        "メソッドの中の行数が、methods.jsonl の合計と違います。",
                        FIX);
            }
        }
        problems.addAll(found.sorted());
    }

    // ---- jsonl ----

    @FunctionalInterface
    private interface RowParser<T> {
        T parse(RowReader row) throws BadRowException;
    }

    /** @param key 重なってはならない値。なければ null */
    private <T> List<T> lines(String name, RowParser<T> parser, Function<T, Object> key) {
        Path file = directory.resolve(name);
        Problems found = new Problems(file);
        List<T> items = new ArrayList<>();
        Set<Object> keys = new HashSet<>();
        try (BoundedLines lines = BoundedLines.open(file)) {
            for (byte[] line = lines.next(); line != null; line = lines.next()) {
                T item = row(line, lines.lineNumber(), parser, found);
                if (item != null && key != null && !keys.add(key.apply(item))) {
                    found.add(lines.lineNumber(), null, "同じ項目の行が重なっています。", FIX);
                }
                if (item != null) {
                    items.add(item);
                }
                if (found.sorted().size() >= MAX_PROBLEMS_PER_FILE) {
                    break;
                }
            }
        } catch (InputException e) {
            found.addAll(e.problems());
        }
        problems.addAll(found.sorted());
        return items;
    }

    private <T> T row(byte[] line, int number, RowParser<T> parser, Problems found) {
        if (InputText.firstInvalidByte(line) >= 0) {
            found.add(number, null, "UTF-8 として読めないバイトがあります。", FIX);
            return null;
        }
        String text = InputText.decodeLenient(line);
        if (text.isBlank()) {
            return null;
        }
        Problems syntax = new Problems(null);
        DocNode node = DocumentParser.parseJson(text, syntax);
        if (!syntax.isEmpty() || node == null || !node.is(DocNode.Type.MAP)) {
            String reason = syntax.isEmpty()
                    ? "JSON のオブジェクトではありません。"
                    : syntax.sorted().getFirst().reason();
            found.add(number, null, reason, FIX);
            return null;
        }
        RowReader row = new RowReader(node, number);
        try {
            row.text("runId");
            rulesetVersion = row.text("rulesetVersion");
            return parser.parse(row);
        } catch (BadRowException e) {
            found.add(number, e.item(), e.getMessage(), FIX);
            return null;
        } catch (ArithmeticException e) {
            found.add(number, null, "行数の和が大きすぎます。", FIX);
            return null;
        }
    }

    private MethodSignature signature(RowReader row, String key) throws BadRowException {
        return signature(row.text(key), key);
    }

    private MethodSignature signature(String text, String key) throws BadRowException {
        MethodSignature signature = signatures.computeIfAbsent(text, MethodSignature::parse);
        if (signature == null) {
            throw new BadRowException(key, "メソッドのシグネチャの形が正しくありません。");
        }
        return signature;
    }

    private FeatureDefinition feature(RowReader row) throws BadRowException {
        List<MethodSelector> selectors = new ArrayList<>();
        for (String text : row.texts("entrypoints")) {
            try {
                selectors.add(MethodSelector.parse(text));
            } catch (MethodSelector.FormatException e) {
                throw new BadRowException("entrypoints", e.getMessage());
            }
        }
        return new FeatureDefinition(row.text("featureId"), row.optionalText("description"), selectors);
    }

    private PlatformRule platformRule(RowReader row) throws BadRowException {
        String id = row.text("ruleId");
        PlatformRule.Granularity granularity = row.choice("granularity", PlatformRule.Granularity.class);
        MatchBy matchBy = row.choice("matchBy", MatchBy.class);
        String pattern = row.text("pattern");
        if (matchBy.granularity() != granularity) {
            throw new BadRowException("matchBy", "粒度と当て方の組が正しくありません。");
        }
        PlatformRuleReader.PatternProblem problem = PlatformRuleReader.checkPattern(matchBy, pattern);
        if (problem != null) {
            throw new BadRowException("pattern", problem.reason());
        }
        return new PlatformRule(id, matchBy, pattern, 0);
    }

    private FileMeasure file(RowReader row, Map<String, Integer> lineByFile) throws BadRowException {
        String path = row.text("relativePath");
        // この行のほかの項目に誤りがあっても、methods.jsonl の行を「ないファイル」としないよう先に覚える
        lineByFile.put(path, row.line());
        boolean parsed =
                switch (row.text("parseStatus")) {
                    case "PARSED" -> true;
                    case "UNPARSED" -> false;
                    default -> throw new BadRowException("parseStatus", "PARSED か UNPARSED ではありません。");
                };
        String reason = row.optionalText("parseFailureReason");
        LineCounts totals = row.counts("totals");
        LineCounts inMethod = row.counts("inMethod");
        LineCounts outside = row.counts("outsideMethod");
        LineCounts unattributed = row.counts("unattributed");
        if (!inMethod.plus(outside).plus(unattributed).equals(totals)) {
            throw new BadRowException("totals", "行数の合計が、内訳の和と違います。");
        }
        return new FileMeasure(
                path,
                row.text("module"),
                parsed ? null : reason == null ? "" : reason,
                totals,
                inMethod,
                outside,
                unattributed);
    }

    private TypeRecord type(RowReader row) throws BadRowException {
        return new TypeRecord(
                row.text("fqcn"),
                row.text("relativePath"),
                row.texts("annotations"),
                row.texts("supertypes"),
                row.flag("isInterface"),
                row.flag("isSpringComponent"));
    }

    private MethodRecord method(
            RowReader row, Map<String, Integer> lineByFile, Map<String, LineCounts> inMethodByFile)
            throws BadRowException {
        String path = knownFile(row, lineByFile);
        int startLine = row.number("startLine", 1);
        LineCounts inMethod = row.counts("inMethod");
        MethodRecord method = new MethodRecord(
                signature(row, "signature"),
                path,
                startLine,
                row.number("endLine", startLine),
                row.choice("implicitRole", ImplicitRole.class),
                inMethod,
                row.texts("annotations"));
        inMethodByFile.merge(path, inMethod, LineCounts::plus);
        return method;
    }

    private static String knownFile(RowReader row, Map<String, Integer> lineByFile) throws BadRowException {
        String path = row.text("relativePath");
        if (!lineByFile.containsKey(path)) {
            throw new BadRowException("relativePath", "files.jsonl にないファイルです。");
        }
        return path;
    }

    private TypeUse typeUse(RowReader row, Map<String, Integer> lineByFile) throws BadRowException {
        return new TypeUse(knownFile(row, lineByFile), signature(row, "user"));
    }

    private CallSite callSite(RowReader row) throws BadRowException {
        return new CallSite(
                row.text("relativePath"),
                row.number("line", 1),
                row.number("column", 1),
                signature(row, "caller"),
                signature(row, "callee"),
                row.number("dispatchTargetCount", 1));
    }

    private UnresolvedCall unresolved(RowReader row) throws BadRowException {
        String path = row.text("relativePath");
        int line = row.number("line", 1);
        String id = row.text("callSiteId");
        String prefix = path + ":" + line + ":";
        String column = id.startsWith(prefix) ? id.substring(prefix.length()) : "";
        if (!column.matches("[1-9][0-9]{0,8}")) {
            throw new BadRowException("callSiteId", "呼び出し箇所の ID が <ファイル>:<行>:<列> の形ではありません。");
        }
        return new UnresolvedCall(
                path,
                line,
                Integer.parseInt(column),
                signature(row, "caller"),
                row.text("expressionText"),
                row.choice("reason", UnresolvedReason.class),
                null);
    }

    private Reach reach(RowReader row, Set<String> featureIds) throws BadRowException {
        String featureId = row.text("featureId");
        if (!featureIds.contains(featureId)) {
            throw new BadRowException("featureId", "features.jsonl にない機能です。");
        }
        MethodSignature signature = signature(row, "signature");
        List<MethodSignature> path = new ArrayList<>();
        for (String step : row.texts("shortestPath")) {
            path.add(signature(step, "shortestPath"));
        }
        if (path.isEmpty() || !path.getLast().equals(signature)) {
            throw new BadRowException("shortestPath", "最短経路が signature で終わっていません。");
        }
        return new Reach(
                featureId,
                signature,
                row.choice("reachKind", ReachKind.class),
                row.number("callCount", 0),
                List.copyOf(path));
    }

    private Diagnostic diagnostic(RowReader row) throws BadRowException {
        return new Diagnostic(
                row.choice("severity", Severity.class),
                row.choice("kind", DiagnosticKind.class),
                row.optionalText("relativePath"),
                row.isNull("line") ? null : (Integer) row.number("line", 1),
                row.text("message"));
    }

    // ---- run.json ----

    private RunInfo run() {
        Path file = directory.resolve("run.json");
        if (!Files.isRegularFile(file)) {
            throw new InputException(
                    DisplayText.quote(file.toString()),
                    null,
                    null,
                    "run.json がありません。中間データの書き出しが途中で止まった実行か、実行のディレクトリではありません。",
                    FIX);
        }
        Problems found = new Problems(file);
        DocNode root = DocumentParser.parseJson(InputText.readText(file), found);
        if (found.isEmpty() && (root == null || !root.is(DocNode.Type.MAP))) {
            found.add(null, null, "JSON のオブジェクトではありません。", FIX);
        }
        RunInfo run = null;
        if (found.isEmpty()) {
            RowReader row = new RowReader(root, 1);
            try {
                run = run(row);
            } catch (BadRowException e) {
                found.add(row.lineOf(e.item()), e.item(), e.getMessage(), FIX);
            }
        }
        if (!found.isEmpty()) {
            throw new InputException(found.sorted());
        }
        return run;
    }

    private static RunInfo run(RowReader row) throws BadRowException {
        String version = row.text("schemaVersion");
        if (!version.split("\\.", 2)[0].equals("2")) {
            throw new BadRowException(
                    "schemaVersion",
                    "中間データの形式の版「" + DisplayText.quote(version) + "」は、この版のツールでは読めません。");
        }
        Instant startedAt;
        try {
            startedAt = Instant.parse(row.text("startedAt"));
        } catch (DateTimeException e) {
            throw new BadRowException("startedAt", "日時の形が正しくありません。");
        }
        RowReader settings = row.map("settings");
        return new RunInfo(
                row.text("runId"),
                row.text("rulesetVersion"),
                row.text("toolVersion"),
                startedAt,
                row.optionalText("sourceRunId"),
                settings.text("command"),
                settings(settings),
                row.text("entrypointDefinitionDigest"),
                row.has("definitionExcludes") ? row.texts("definitionExcludes") : List.of());
    }

    private static Settings settings(RowReader row) throws BadRowException {
        Settings settings = new Settings();
        for (Key key : List.of(Key.PROJECT_ROOT, Key.ENTRYPOINTS, Key.PLATFORM, Key.CONFIG, Key.OUTPUT_DIR)) {
            String text = row.optionalText(key.id());
            settings.put(key, text == null ? null : path(key, text), Origin.SOURCE_RUN);
        }
        List<Path> classpath = new ArrayList<>();
        for (String text : row.texts(Key.CLASSPATH.id())) {
            classpath.add(path(Key.CLASSPATH, text));
        }
        List<Format> formats = new ArrayList<>();
        for (String text : row.texts(Key.FORMAT.id())) {
            formats.add(find(Key.FORMAT, text, Format.values(), Format::id));
        }
        if (formats.isEmpty()) {
            throw new BadRowException(Key.FORMAT.id(), "出力の形式が空です。");
        }
        settings.put(Key.CLASSPATH, List.copyOf(classpath), Origin.SOURCE_RUN);
        settings.put(Key.FORMAT, List.copyOf(formats), Origin.SOURCE_RUN);
        settings.put(
                Key.ALLOCATION, row.choice(Key.ALLOCATION.id(), AllocationMode.class), Origin.SOURCE_RUN);
        settings.put(Key.RULESET_VERSION, row.text(Key.RULESET_VERSION.id()), Origin.SOURCE_RUN);
        String language = row.text(Key.LANG.id());
        settings.put(Key.LANG, find(Key.LANG, language, Language.values(), Language::id), Origin.SOURCE_RUN);
        settings.put(Key.INCLUDE_TESTS, row.flag(Key.INCLUDE_TESTS.id()), Origin.SOURCE_RUN);
        for (Key key : List.of(Key.MODULES, Key.EXCLUDE_MODULES, Key.EXCLUDE)) {
            settings.put(key, row.texts(key.id()), Origin.SOURCE_RUN);
        }
        return settings;
    }

    private static Path path(Key key, String text) throws BadRowException {
        try {
            return Path.of(text);
        } catch (InvalidPathException e) {
            throw new BadRowException(key.id(), "パスとして正しくありません。");
        }
    }

    private static <E> E find(Key key, String text, E[] choices, Function<E, String> name) throws BadRowException {
        for (E choice : choices) {
            if (name.apply(choice).equals(text)) {
                return choice;
            }
        }
        throw new BadRowException(key.id(), "値「" + DisplayText.quote(text) + "」が正しくありません。");
    }
}
