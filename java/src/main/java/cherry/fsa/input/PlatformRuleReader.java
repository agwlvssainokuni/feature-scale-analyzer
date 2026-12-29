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

package cherry.fsa.input;

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.Glob;
import cherry.fsa.core.InputException;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.input.PlatformRule.MatchBy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 基盤コード定義（YAML・JSON・CSV）を読む。どの形式でも、同じ内容なら同じ規則の並びになる。
 *
 * <p>形式は TypeScript 版と共通で、TypeScript の関数の規則（{@code unit}）は形だけ見て読み飛ばす。
 */
public final class PlatformRuleReader {

    private static final List<String> RULE_KEYS = List.of("id", "file", "class", "method", "unit");
    private static final List<String> CLASS_KEYS = List.of("package", "fqcn", "suffix", "annotation");
    private static final List<String> CSV_HEADER = List.of("id", "granularity", "matchBy", "pattern");
    private static final String TARGET_FIX = "file・class・method・unit のどれか 1 つだけを書いてください（2 つ当てたいときは規則を分けます）。";
    private static final String UNIT_FIX = "TypeScript の関数を「unit: src/app/Layout.tsx#Layout」の形で書いてください。";
    private static final String CLASS_FIX = "class には package・fqcn・suffix・annotation のどれか 1 つだけを書いてください。";

    private final Problems problems;
    private final List<PlatformRule> rules = new ArrayList<>();
    private final Set<String> ids = new HashSet<>();
    private int written;
    private int skipped;

    private PlatformRuleReader(Problems problems) {
        this.problems = problems;
    }

    /** 誤りがあれば problems に記録する。 */
    public static List<PlatformRule> read(Path file, Problems problems) {
        PlatformRuleReader reader = new PlatformRuleReader(problems);
        if (InputText.hasExtension(file, ".csv")) {
            try {
                reader.csv(InputText.readText(file));
            } catch (InputException e) {
                problems.addAll(e.problems());
            }
        } else if (InputText.hasExtension(file, ".yaml", ".yml", ".json")) {
            DocNode root = DocumentParser.read(file, problems);
            if (root != null) {
                reader.document(root);
            } else if (problems.isEmpty()) {
                problems.add(null, null, "中身がありません。", "rules に規則の並びを書いてください（0 件なら rules: []）。");
            }
        } else {
            problems.add(
                    null,
                    null,
                    "基盤コード定義として読めない拡張子です。",
                    "基盤コード定義は YAML（.yaml・.yml）・JSON（.json）・CSV（.csv）のどれかで書き、その拡張子を付けてください。");
        }
        if (reader.skipped > 0 && reader.skipped == reader.written) {
            problems.add(
                    null,
                    null,
                    "Java の規則が 1 つもありません（定義を取り違えていませんか）。",
                    "file・class・method の規則を書いてください（unit は TypeScript 版だけが使います）。");
        }
        return List.copyOf(reader.rules);
    }

    private void document(DocNode root) {
        MapReader map = MapReader.of(root, "", List.of("schemaVersion", "rules"), problems);
        if (map == null) {
            return;
        }
        map.checkSchemaVersion();
        String fix = "規則の並びを書いてください（0 件なら rules: []）。";
        if (!map.require("rules", fix)) {
            return;
        }
        List<DocNode> items = map.list("rules", fix);
        written = items.size();
        for (int i = 0; i < items.size(); i++) {
            String path = "rules[" + i + "]";
            MapReader rule = MapReader.of(items.get(i), path, RULE_KEYS, problems);
            if (rule != null) {
                String id = ruleId(rule.optionalString("id", MapReader.ID_FIX), i + 1, rule.line(), path + ".id");
                target(rule, path, id);
            }
        }
    }

    private void target(MapReader rule, String path, String id) {
        List<String> targets =
                RULE_KEYS.stream().skip(1).filter(rule::has).toList();
        if (targets.size() != 1) {
            problems.add(rule.line(), path, "file・class・method・unit のちょうど 1 つが書かれていません。", TARGET_FIX);
            return;
        }
        switch (targets.getFirst()) {
            case "file" -> add(rule, "file", id, MatchBy.GLOB);
            case "method" -> add(rule, "method", id, MatchBy.SIGNATURE);
            case "unit" -> {
                String pattern = rule.string("unit", UNIT_FIX);
                if (pattern != null) {
                    skipUnit(pattern, rule.get("unit").line(), rule.itemPath("unit"));
                }
            }
            default -> {
                MapReader byClass = MapReader.of(rule.get("class"), path + ".class", CLASS_KEYS, problems);
                if (byClass == null) {
                    return;
                }
                List<MatchBy> written = Arrays.stream(MatchBy.values())
                        .filter(m -> byClass.has(m.key()))
                        .toList();
                if (written.size() == 1) {
                    add(byClass, written.getFirst().key(), id, written.getFirst());
                } else {
                    problems.add(byClass.line(), path + ".class", "当て方がちょうど 1 つ書かれていません。", CLASS_FIX);
                }
            }
        }
    }

    private void skipUnit(String pattern, int line, String item) {
        if (pattern.isBlank()) {
            problems.add(line, item, "unit が空です。", UNIT_FIX);
        }
        skipped++;
    }

    private void add(MapReader map, String key, String id, MatchBy matchBy) {
        String pattern = map.string(key, "文字列で書いてください。");
        if (pattern != null) {
            add(id, matchBy, pattern, map.get(key).line(), map.itemPath(key));
        }
    }

    private void csv(String text) {
        List<Csv.Row> rows;
        try {
            rows = Csv.parse(text);
        } catch (Csv.FormatException e) {
            problems.add(e.line(), null, "CSV として読めません（" + e.getMessage() + "）。", "二重引用符で囲んだ値の書き方を確かめてください。");
            return;
        }
        rows = rows.stream()
                .filter(row -> row.values().stream().anyMatch(v -> !v.isEmpty()))
                .toList();
        String headerFix = "最初の行に id,granularity,matchBy,pattern と書いてください。";
        if (rows.isEmpty()) {
            problems.add(null, null, "中身がありません。", headerFix);
            return;
        }
        if (!rows.getFirst().values().equals(CSV_HEADER)) {
            problems.add(rows.getFirst().line(), null, "見出しの行が正しくありません。", headerFix);
            return;
        }
        written = rows.size() - 1;
        for (int i = 1; i < rows.size(); i++) {
            csvRule(rows.get(i), i);
        }
    }

    private void csvRule(Csv.Row row, int number) {
        List<String> values = row.values();
        if (values.size() != CSV_HEADER.size()) {
            problems.add(
                    row.line(),
                    null,
                    "列の数が " + values.size() + " です。",
                    "4 列（id,granularity,matchBy,pattern）で書いてください。カンマを含む値は二重引用符で囲みます。");
            return;
        }
        String id = ruleId(values.get(0).isEmpty() ? null : values.get(0), number, row.line(), "id");
        if (values.get(1).equals("UNIT") && values.get(2).equals("SIGNATURE")) {
            skipUnit(values.get(3), row.line(), "pattern");
            return;
        }
        for (MatchBy matchBy : MatchBy.values()) {
            if (matchBy.granularity().name().equals(values.get(1))
                    && matchBy.name().equals(values.get(2))) {
                add(id, matchBy, values.get(3), row.line(), "pattern");
                return;
            }
        }
        problems.add(
                row.line(),
                "granularity",
                "粒度と当て方の組「" + DisplayText.quote(values.get(1)) + ","
                        + DisplayText.quote(values.get(2)) + "」が正しくありません。",
                "FILE,GLOB・CLASS,FQCN・CLASS,PACKAGE・CLASS,SUFFIX・CLASS,ANNOTATION・METHOD,SIGNATURE・UNIT,SIGNATURE のどれかを書いてください。");
    }

    /** 書かれた id か、省いたときの {@code rule-<番号>}。 */
    private String ruleId(String written, int number, int line, String item) {
        String id = written == null ? "rule-" + number : written;
        if (!MapReader.ID.matcher(id).matches()) {
            problems.add(line, item, "規則の id「" + DisplayText.quote(id) + "」の形が正しくありません。", MapReader.ID_FIX);
        } else if (!ids.add(id)) {
            problems.add(
                    line, item, "規則の id「" + id + "」が重なっています。", "id はファイルの中で一意にしてください（省いた規則には rule-<番号> が付きます）。");
        }
        return id;
    }

    private void add(String id, MatchBy matchBy, String pattern, int line, String item) {
        PatternProblem problem = checkPattern(matchBy, pattern);
        if (problem != null) {
            problems.add(line, item, problem.reason(), problem.fix());
        } else {
            rules.add(new PlatformRule(id, matchBy, pattern, line));
        }
    }

    /** パターンの書き方の誤り。 */
    public record PatternProblem(String reason, String fix) {}

    /** 正しければ null。 */
    public static PatternProblem checkPattern(MatchBy matchBy, String pattern) {
        String shown = "「" + DisplayText.quote(pattern) + "」";
        return switch (matchBy) {
            case GLOB -> {
                String reason = Glob.check(pattern);
                yield reason == null ? null : new PatternProblem(reason, Glob.FIX);
            }
            case SIGNATURE -> {
                try {
                    MethodSelector.parse(pattern);
                    yield null;
                } catch (MethodSelector.FormatException e) {
                    yield new PatternProblem(e.getMessage(), e.fix());
                }
            }
            case FQCN, ANNOTATION ->
                MethodSelector.isTypeName(pattern) && pattern.indexOf('.') >= 0
                        ? null
                        : new PatternProblem(
                                shown + "が FQCN ではありません。", "パッケージを含めた FQCN で書いてください（入れ子の型は cherry.app.Outer$Inner）。");
            case PACKAGE ->
                MethodSelector.isTypeName(pattern) && pattern.indexOf('$') < 0
                        ? null
                        : new PatternProblem(shown + "がパッケージの名前ではありません。", "パッケージの名前を書いてください（例：cherry.app.common）。");
            case SUFFIX ->
                !pattern.isEmpty() && pattern.codePoints().allMatch(Character::isJavaIdentifierPart)
                        ? null
                        : new PatternProblem(shown + "がクラス名の終わりとして正しくありません。", "クラス名の終わりの文字を書いてください（例：Util）。");
        };
    }
}
