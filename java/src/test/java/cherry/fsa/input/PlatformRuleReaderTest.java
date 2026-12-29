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

import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.core.InputProblem;
import cherry.fsa.input.PlatformRule.MatchBy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlatformRuleReaderTest {

    @TempDir
    Path directory;

    private final Problems problems = new Problems(null);

    private List<PlatformRule> read(String name, String text) throws IOException {
        return PlatformRuleReader.read(Files.writeString(directory.resolve(name), text), problems);
    }

    private static List<String> summary(List<PlatformRule> rules) {
        return rules.stream()
                .map(r -> r.ruleId() + " " + r.matchBy() + " " + r.pattern())
                .toList();
    }

    @Test
    void 形式によらず同じ規則になる() throws IOException {
        List<PlatformRule> yaml = read("p.yaml", """
                schemaVersion: "1.0"
                rules:
                  - id: util
                    file: "**/common/**/*.java"
                  - class: { suffix: Util }
                  - class: { fqcn: "a.b.Outer$Inner" }
                  - method: a.b.C#run(java.lang.String,int)
                """);
        List<PlatformRule> csv = read("p.csv", """
                id,granularity,matchBy,pattern
                util,FILE,GLOB,**/common/**/*.java

                ,CLASS,SUFFIX,Util
                ,CLASS,FQCN,a.b.Outer$Inner
                ,METHOD,SIGNATURE,"a.b.C#run(java.lang.String,int)"
                """);
        List<PlatformRule> json = read("p.json", """
                {"rules": [{"id": "util", "file": "**/common/**/*.java"}, {"class": {"suffix": "Util"}},
                {"class": {"fqcn": "a.b.Outer$Inner"}}, {"method": "a.b.C#run(java.lang.String,int)"}]}
                """);
        assertThat(problems.sorted()).isEmpty();
        assertThat(summary(yaml))
                .containsExactly(
                        "util GLOB **/common/**/*.java",
                        "rule-2 SUFFIX Util",
                        "rule-3 FQCN a.b.Outer$Inner",
                        "rule-4 SIGNATURE a.b.C#run(java.lang.String,int)")
                .isEqualTo(summary(csv))
                .isEqualTo(summary(json));
        assertThat(yaml).extracting(PlatformRule::matchBy).startsWith(MatchBy.GLOB, MatchBy.SUFFIX);
        assertThat(csv).extracting(PlatformRule::line).containsExactly(2, 4, 5, 6);
    }

    @Test
    void TypeScriptの規則は_番号だけ数えて読み飛ばす() throws IOException {
        List<PlatformRule> yaml = read("p.yaml", """
                rules:
                  - unit: src/app/Layout.tsx#Layout
                  - class: { suffix: Util }
                """);
        List<PlatformRule> csv = read("p.csv", """
                id,granularity,matchBy,pattern
                ,UNIT,SIGNATURE,src/app/Layout.tsx#Layout
                ,CLASS,SUFFIX,Util
                """);
        assertThat(problems.sorted()).isEmpty();
        assertThat(summary(yaml)).containsExactly("rule-2 SUFFIX Util").isEqualTo(summary(csv));
    }

    /** TypeScript 版のテストも同じファイルを読む。 */
    @ParameterizedTest
    @ValueSource(strings = {"accepted", "rejected"})
    void TypeScript版と同じ例を受け付け_同じ例を誤りにする(String kind) throws IOException {
        try (Stream<Path> files = Files.list(Path.of("../testdata/platform", kind))) {
            assertThat(files).isNotEmpty().allSatisfy(file -> {
                Problems found = new Problems(null);
                PlatformRuleReader.read(file, found);
                assertThat(found.isEmpty()).as("%s %s", file, found.sorted()).isEqualTo(kind.equals("accepted"));
            });
        }
    }

    @Test
    void 誤りを集める() throws IOException {
        read("p.yaml", """
                rules:
                  - class: { suffix: Util, package: a.b }
                  - file: "a**"
                    method: a.B#run
                  - class: { annotation: Configuration }
                  - id: rule-1
                    class: { package: "a.b$c" }
                  - file: "/abs"
                """);
        assertThat(problems.sorted())
                .extracting(InputProblem::item)
                .containsExactly("rules[0].class", "rules[1]", "rules[2].class.annotation", "rules[3].id",
                        "rules[3].class.package", "rules[4].file");
    }

    @Test
    void CSVの形の誤り() throws IOException {
        read("a.csv", "id,granularity\n");
        read("b.csv", "id,granularity,matchBy,pattern\nx,FILE,FQCN,a.B\ny,FILE,GLOB,a,b\n");
        read("c.csv", "id,granularity,matchBy,pattern\nx,FILE,GLOB,\"a\n");
        read("d.csv", "");
        assertThat(problems.sorted())
                .extracting(InputProblem::reason)
                .containsExactlyInAnyOrder(
                        "見出しの行が正しくありません。",
                        "粒度と当て方の組「FILE,FQCN」が正しくありません。",
                        "列の数が 5 です。",
                        "CSV として読めません（二重引用符が閉じていません）。",
                        "中身がありません。");
    }
}
