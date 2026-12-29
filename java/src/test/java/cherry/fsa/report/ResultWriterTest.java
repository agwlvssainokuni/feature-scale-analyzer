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

import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.allocate.Allocation;
import cherry.fsa.allocate.FeatureSize;
import cherry.fsa.allocate.Reconciliation;
import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Bucket;
import cherry.fsa.core.Fraction;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ShareKind;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.input.Language;
import cherry.fsa.input.Settings;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.SettingsResolver;
import cherry.fsa.json.Table;
import cherry.fsa.run.RunDirectory;
import cherry.fsa.run.RunInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResultWriterTest {

    @TempDir
    Path work;

    private static final Instant STARTED_AT = Instant.parse("2026-01-02T03:04:05Z");

    private static LineAmounts code(int numerator, int denominator) {
        return new LineAmounts(Fraction.of(numerator, denominator), Fraction.ZERO, Fraction.ZERO);
    }

    private static FeatureSize feature(String id, LineAmounts total) {
        Map<ShareKind, LineAmounts> byKind = new EnumMap<>(ShareKind.class);
        byKind.put(ShareKind.DIRECT, LineAmounts.ZERO);
        byKind.put(ShareKind.ALLOCATED, total);
        byKind.put(ShareKind.IMPLICIT, LineAmounts.ZERO);
        return new FeatureSize(id, total, byKind, 1);
    }

    private static Allocation allocation(LineAmounts sum, LineAmounts difference, FeatureSize... features) {
        Map<Bucket, LineAmounts> buckets = new EnumMap<>(Bucket.class);
        for (Bucket bucket : Bucket.values()) {
            buckets.put(bucket, LineAmounts.ZERO);
        }
        return new Allocation(
                AllocationMode.EQUAL_REACH,
                List.of(),
                List.of(features),
                buckets,
                Map.of("a|b", code(1, 1)),
                new Reconciliation(new LineCounts(1, 0, 0), sum, difference, List.of()),
                List.of());
    }

    private String report(Allocation allocation, List<UnresolvedCall> unresolved, String lang) throws Exception {
        Settings settings = SettingsResolver.resolve(
                        new SettingsResolver.Arguments().put(Key.LANG, lang).put(Key.FORMAT, "csv,md"),
                        List.of(),
                        work)
                .settings()
                .withDefaults(work);
        RunDirectory directory = RunDirectory.create(work.resolve("out"), STARTED_AT, new Random());
        RunInfo run = new RunInfo(
                directory.runId(), "=1+1", "0.0.0", STARTED_AT, null, "analyze", settings, "sha256:0", List.of());
        ResultWriter.write(directory, new ReportModel(run, allocation, unresolved, List.of()));
        return Files.readString(directory.report());
    }

    @Test
    void 整合しなければ行き先ごとの正確な値を示す() throws Exception {
        String report = report(
                allocation(code(2, 3), code(1, 3), feature("A", code(1, 3)), feature("B", code(1, 3))),
                List.of(),
                "ja");
        assertThat(report)
                .contains("| code | 1 | 0.67 | 1/3 | NG |", "| comment | 0 | 0.00 | 0 | OK |", "総合の判定：NG")
                .contains("A | 1/3 | 0 | 0 |", "B | 1/3 | 0 | 0 |", "| 0 | 0 | 0 |");
    }

    @Test
    void 未解決の呼び出しは理由ごとに50件まで並べる() throws Exception {
        List<UnresolvedCall> calls = new ArrayList<>();
        for (int i = 1; i <= 52; i++) {
            calls.add(new UnresolvedCall(
                    "p/A.java",
                    i,
                    1,
                    MethodSignature.parse("p.A#<init>()"),
                    "x | y",
                    UnresolvedReason.RECEIVER_UNKNOWN,
                    null));
        }
        String report = report(allocation(code(1, 1), LineAmounts.ZERO, feature("A", code(1, 1))), calls, "en");
        assertThat(report)
                .contains("| p/A.java | 50 | p.A#\\<init>() | x \\| y |")
                .doesNotContain("| p/A.java | 51 |")
                .contains("| RECEIVER_UNKNOWN | 52 |")
                .contains("| a\\|b | 1.00 | 0.00 | 0.00 |");
        assertThat(report.lines().filter(line -> line.contains("2 more"))).hasSize(1);
    }

    @Test
    void 式として動く値に印を付けたときはレポートに書く() throws Exception {
        String report = report(allocation(code(1, 1), LineAmounts.ZERO, feature("-A", code(1, 1))), List.of(), "ja");
        try (var files = Files.walk(work)) {
            Path csv = files.filter(p -> p.endsWith("features.csv")).findFirst().orElseThrow();
            assertThat(Files.readString(csv).lines().skip(1)).singleElement().asString()
                    .contains(",'=1+1,EQUAL_REACH,'-A,1,0,0,");
        }
        assertThat(report).doesNotContain("先頭に ' を付けた値はありません");
    }

    @Test
    void csvは区切りと引用符と改行を引用する() throws Exception {
        Path file = work.resolve("x.csv");
        Table<List<Object>> table = new Table<List<Object>>()
                .column("a", row -> row.get(0))
                .column("b", row -> row.get(1));
        boolean guarded = CsvFile.write(
                file, table, List.of(List.of("x,\"y\"", "1\n2"), List.of(-1, Fraction.of(-1, 2))));
        assertThat(guarded).isFalse();
        assertThat(file).hasContent("a,b\n\"x,\"\"y\"\"\",\"1\n2\"\n-1,-1/2\n");
        Path second = work.resolve("y.csv");
        assertThat(CsvFile.write(second, table, List.of(List.of("@x", "a=1")))).isTrue();
        assertThat(second).hasContent("a,b\n'@x,a=1\n");
    }

    @Test
    void 文言は日本語と英語で同じ値を使う() {
        String[] values = {"<0>", "<1>", "<2>", "<3>", "<4>", "<5>"};
        for (Message message : Message.values()) {
            String ja = message.text(Language.JA, (Object[]) values);
            String en = message.text(Language.EN, (Object[]) values);
            for (String value : values) {
                assertThat(en.contains(value)).as("%s %s", message, value).isEqualTo(ja.contains(value));
            }
        }
    }
}
