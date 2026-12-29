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

package cherry.fsa.report;

import cherry.fsa.input.Language;

/** 言語で変わる文言。{@code {0}} の形の場所に値を入れる。両方の言語を必ず書くので、文言が欠けることはない。 */
public enum Message {
    PROGRESS_MEASURE(
            "規模計測が終わりました（ファイル {0} 件、メソッド {1} 件）", "Size measurement finished ({0} files, {1} methods)"),
    PROGRESS_REACH(
            "到達解析が終わりました（機能 {0} 件、呼び出し箇所 {1} 件）",
            "Reachability analysis finished ({0} features, {1} call sites)"),
    PROGRESS_ALLOCATE(
            "按分と出力が終わりました（総量の整合 {0}）", "Allocation and output finished (reconciliation {0})"),
    SUMMARY(
            "要約：総量の整合 {0}、未解決の呼び出し {1} 件、解析不可のファイル {2} 件、出力先 {3}",
            "Summary: reconciliation {0}, unresolved calls {1}, unparsed files {2}, output {3}"),
    SUMMARY_NG("NG（差 code {0}、comment {1}、blank {2}）", "NG (difference code {0}, comment {1}, blank {2})"),
    SINGLE_MODULE_NO_BUILD_DEFINITION(
            "モジュール：ビルド定義（pom.xml・settings.gradle(.kts)）がないため、ルート直下を1つのモジュールとして扱いました。",
            "Modules: there is no build definition (pom.xml or settings.gradle(.kts)), so the root was treated as a single module."),
    SINGLE_MODULE_NO_SUBMODULES(
            "モジュール：ビルド定義にサブモジュールがないため、ルート直下を1つのモジュールとして扱いました。",
            "Modules: the build definition has no submodules, so the root was treated as a single module."),
    ENTRYPOINT_NOT_FOUND(
            "警告：機能 {0} の起点 {1} に当てはまるメソッドがありません（ほかの起点の解析は続けます）。入れ子の型は $ で区切って書きます（例：cherry.app.Outer$Inner#run）。",
            "Warning: no method matches entry point {1} of feature {0} (the other entry points are still analyzed). Write nested types with $ (for example cherry.app.Outer$Inner#run)."),
    RUN_DIRECTORY_KEPT(
            "途中まで書いた実行のディレクトリを残しました：{0}", "The partly written run directory was kept: {0}"),
    SUGGEST_PROGRESS(
            "構造の解析が終わりました（ファイル {0} 件、メソッド {1} 件）", "Structure analysis finished ({0} files, {1} methods)"),
    SUGGEST_CANDIDATES(
            "候補：リクエストマッピング {0} 件、イベントリスナー {1} 件、定期実行 {2} 件、CommandLineRunner・ApplicationRunner {3} 件（合計 {4} 件）",
            "Candidates: {0} request mappings, {1} event listeners, {2} scheduled methods, {3} CommandLineRunner/ApplicationRunner ({4} in total)"),
    SUGGEST_NO_CANDIDATES(
            "候補なし：エントリポイントの候補が見つかりませんでした。空のひな形を出力します。",
            "No candidates: no entry point candidates were found. An empty template is written."),
    SUGGEST_UNPARSED(
            "解析できなかったファイルが {0} 件あります（そのファイルの候補は拾えません）。",
            "{0} files could not be parsed (their candidates are not picked up)."),
    SUGGEST_WROTE(
            "ひな形を書きました：{0}（機能 ID と説明は仮の値です。直してから analyze に渡してください）",
            "Template written: {0} (feature IDs and descriptions are placeholders; edit them before passing the file to analyze)"),

    TITLE("# 機能別のコード規模", "# Code size by feature"),
    RUN_ID("- 実行ID：{0}", "- Run ID: {0}"),
    SOURCE_RUN_ID("- 元の実行ID：{0}", "- Source run ID: {0}"),
    RULESET_VERSION("- ルールのバージョン：{0}", "- Ruleset version: {0}"),
    TOOL_VERSION("- ツールの版：{0}", "- Tool version: {0}"),
    STARTED_AT("- 開始時刻（UTC）：{0}", "- Started at (UTC): {0}"),
    ALLOCATION_MODE("- 按分方式：{0}", "- Allocation mode: {0}"),
    DIAGNOSTICS(
            "- 診断：未解決の呼び出し {0} 件、解析不可のファイル {1} 件", "- Diagnostics: {0} unresolved calls, {1} unparsed files"),

    RECONCILIATION_HEADING("## 総量の整合", "## Reconciliation"),
    RECONCILIATION_DESCRIPTION(
            "各機能の合計 ＋ 基盤・共通枠 ＋ 未到達・未帰属・解析不可の枠 ＝ 全体総量 が成り立つかを、code・comment・blank のそれぞれで確かめます。",
            "Checks, for code, comment and blank separately, that the sum of features + the platform bucket + the unreached, unattributed and unparsed buckets equals the total."),
    RECONCILIATION_TABLE(
            "| 区分 | 全体総量 | 行き先の合計 | 差 | 判定 |\n|---|---:|---:|---:|---|",
            "| Line class | Total | Sum of targets | Difference | Result |\n|---|---:|---:|---:|---|"),
    RECONCILIATION_OVERALL(
            "総合の判定：{0}（各機能の合計 ＋ 4つの枠 ＝ 全体総量 を、丸める前の正確な値で確かめています）",
            "Overall result: {0} (checked with exact values before rounding: sum of features + 4 buckets = total)"),
    TARGETS_HEADING("### 行き先ごとの合計（正確な値）", "### Sum of each target (exact values)"),
    TARGETS_TABLE(
            "| 行き先 | code | comment | blank |\n|---|---:|---:|---:|",
            "| Target | code | comment | blank |\n|---|---:|---:|---:|"),
    TARGET_FEATURE("機能 {0}", "Feature {0}"),
    ROUNDING_NOTE(
            "注記：表示は小数第2位で四捨五入しています。丸めのため、表示上の合計が全体総量と次のとおり違います（正確な値での整合の判定には影響しません）。",
            "Note: values are shown rounded half up to two decimal places. Because of rounding, the displayed sum differs from the total as follows (the reconciliation with exact values is not affected)."),
    ROUNDING_NOTE_ITEM(
            "- {0}：表示上の合計 {1}、全体総量 {2}、差 {3}", "- {0}: displayed sum {1}, total {2}, difference {3}"),

    FEATURES_HEADING("## 機能別の規模", "## Size by feature"),
    FEATURES_DESCRIPTION(
            "内訳は、直接到達（その機能だけが到達したメソッドの行）・按分で受け取った分（複数の機能で分けた行と、メソッド外の行）・暗黙の紐づけ（クラス単位で紐づけたメソッドの行と、メソッドのないファイルを、使う機能で等分した行）で、3つの和は機能の規模と等しくなります。表示は小数第2位で四捨五入しています。",
            "The breakdown is direct (lines of methods reached only by that feature), allocated (lines split among several features and lines outside methods) and implicit (lines of methods linked at class level, and lines of files without methods, split equally among the features that use them); the three add up to the size of the feature. Values are rounded half up to two decimal places."),
    FEATURES_TABLE(
            "| 機能 | code | comment | blank | 直接到達（code） | 按分で受け取った分（code） | 暗黙の紐づけ（code） | 到達したメソッド |\n|---|---:|---:|---:|---:|---:|---:|---:|",
            "| Feature | code | comment | blank | Direct (code) | Allocated (code) | Implicit (code) | Reached methods |\n|---|---:|---:|---:|---:|---:|---:|---:|"),
    FEATURES_EMPTY("機能の定義がありません。", "No features are defined."),

    PLATFORM_HEADING("## 基盤・共通枠", "## Platform and common code"),
    PLATFORM_DESCRIPTION(
            "基盤コード定義に当てはまった行で、機能には按分していません。規則ごとの行数です（1つの行は、定義に書いた順で最初に当てはまった規則に数えます。ファイル単位の規則を先に見ます）。",
            "Lines that match the platform code definition; they are not allocated to features. Lines per rule (each line counts for the first matching rule in the order written in the definition; file rules are checked first)."),
    PLATFORM_TABLE(
            "| 規則 | code | comment | blank |\n|---|---:|---:|---:|",
            "| Rule | code | comment | blank |\n|---|---:|---:|---:|"),
    PLATFORM_TOTAL("合計", "Total"),
    PLATFORM_EMPTY("基盤コード定義の規則がありません。", "The platform code definition has no rules."),

    BUCKETS_HEADING("## 未到達・未帰属・解析不可の枠", "## Unreached, unattributed and unparsed"),
    BUCKETS_DESCRIPTION(
            "未到達はどの機能も到達しないメソッドとそのファイルのメソッド外の行と、どの機能も使わないファイル（メソッドのないもの）の行、未帰属はどのメソッドにも型にも属さない行（ファイル末尾のコメントなど）、解析不可は構文を解析できなかったファイルのすべての行です。",
            "Unreached: methods that no feature reaches, the share of their file outside methods, and files without methods that no feature uses. Unattributed: lines that belong to no method or type (such as comments at the end of a file). Unparsed: every line of a file whose syntax could not be parsed."),
    BUCKETS_TABLE(
            "| 枠 | code | comment | blank |\n|---|---:|---:|---:|",
            "| Bucket | code | comment | blank |\n|---|---:|---:|---:|"),
    BUCKET_PLATFORM("基盤（PLATFORM）", "Platform (PLATFORM)"),
    BUCKET_UNREACHED("未到達（UNREACHED）", "Unreached (UNREACHED)"),
    BUCKET_UNATTRIBUTED("未帰属（UNATTRIBUTED）", "Unattributed (UNATTRIBUTED)"),
    BUCKET_UNPARSED("解析不可（UNPARSED）", "Unparsed (UNPARSED)"),

    REVIEW_HEADING("## 要確認", "## Items to review"),
    UNRESOLVED_HEADING("### 未解決の呼び出し", "### Unresolved calls"),
    UNRESOLVED_NONE("未解決の呼び出しはありません。", "There are no unresolved calls."),
    UNRESOLVED_COUNTS_TABLE("| 理由 | 件数 |\n|---|---:|", "| Reason | Count |\n|---|---:|"),
    UNRESOLVED_REASON_HEADING("#### {0}（{1} 件）", "#### {0} ({1})"),
    UNRESOLVED_TABLE(
            "| ファイル | 行 | 呼び出し元 | 式 |\n|---|---:|---|---|", "| File | Line | Caller | Expression |\n|---|---:|---|---|"),
    UNRESOLVED_MORE(
            "ほかに {0} 件あります。すべては intermediate/unresolved.jsonl を見てください。",
            "{0} more. See intermediate/unresolved.jsonl for all of them."),
    UNPARSED_HEADING("### 解析できなかったファイル", "### Files that could not be parsed"),
    UNPARSED_NONE("解析できなかったファイルはありません。", "Every file was parsed."),
    UNPARSED_TABLE("| ファイル | 理由 |\n|---|---|", "| File | Reason |\n|---|---|"),

    METHOD_HEADING("## 算出方法", "## Method"),
    METHOD_MEASUREMENT(
            "- 計測の規則：行は cloc と同じ決まりで code・comment・blank に分け、メソッドの中・メソッド外・未帰属に分けて数えました。",
            "- Measurement: lines are classified into code, comment and blank with the same rules as cloc, and counted inside methods, outside methods and unattributed."),
    METHOD_EQUAL_REACH(
            "- 按分の方式：EQUAL_REACH（メソッドの行を、到達した機能の数で均等に分けました）",
            "- Allocation mode: EQUAL_REACH (the lines of a method are split equally among the features that reach it)"),
    METHOD_CALL_COUNT(
            "- 按分の方式：CALL_COUNT（メソッドの行を、機能ごとの呼び出し回数の比で分けました。起点と暗黙の紐づけは回数に 1 を足します）",
            "- Allocation mode: CALL_COUNT (the lines of a method are split by the number of calls from each feature; entry points and implicit links add 1)"),
    METHOD_SOURCE_RUN(
            "- 元の実行ID：{0}（この結果は、元の実行の中間データから按分と出力だけをやり直したものです）",
            "- Source run ID: {0} (this result redid only the allocation and the output from the intermediate data of that run)"),
    METHOD_CSV_GUARDED(
            "- csv：表計算ソフトで式として動かないよう、=・+・-・@・タブ・CR で始まる文字列の値の先頭に ' を付けました。",
            "- csv: a ' was added in front of text values starting with =, +, -, @, tab or CR so that spreadsheets do not run them as formulas."),
    METHOD_CSV_NOT_GUARDED("- csv：先頭に ' を付けた値はありません。", "- csv: no value needed a leading '."),
    METHOD_DEFINITION_EXCLUDES(
            "- エントリポイント定義で計測から外したファイル：{0}", "- Files excluded by the entry point definition: {0}"),
    SETTINGS_HEADING("### 使った設定", "### Settings used"),
    SETTINGS_TABLE("| 設定 | 値 | 出どころ |\n|---|---|---|", "| Setting | Value | Source |\n|---|---|---|");

    private final String japanese;
    private final String english;

    Message(String japanese, String english) {
        this.japanese = japanese;
        this.english = english;
    }

    /** 数は桁区切りを付けずにそのまま入れる。 */
    public String text(Language language, Object... values) {
        String pattern = language == Language.JA ? japanese : english;
        StringBuilder text = new StringBuilder();
        int start = 0;
        for (int open = pattern.indexOf('{'); open >= 0; open = pattern.indexOf('{', start)) {
            int close = pattern.indexOf('}', open);
            text.append(pattern, start, open)
                    .append(values[Integer.parseInt(pattern, open + 1, close, 10)]);
            start = close + 1;
        }
        return text.append(pattern, start, pattern.length()).toString();
    }
}
