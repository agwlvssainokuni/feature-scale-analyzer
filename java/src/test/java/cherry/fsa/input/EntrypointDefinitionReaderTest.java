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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class EntrypointDefinitionReaderTest {

    @TempDir
    Path directory;

    private EntrypointDefinition read(String name, String text, Problems problems) throws IOException {
        Path file = Files.writeString(directory.resolve(name), text);
        return EntrypointDefinitionReader.read(file, problems);
    }

    private EntrypointDefinition readOk(String name, String text) throws IOException {
        Problems problems = new Problems(null);
        EntrypointDefinition definition = read(name, text, problems);
        assertThat(problems.sorted()).isEmpty();
        return definition;
    }

    private List<InputProblem> readNg(String text) throws IOException {
        Problems problems = new Problems(null);
        assertThat(read("entrypoints.yaml", text, problems)).isNull();
        return problems.sorted();
    }

    private static final String SHARED = """
            schemaVersion: "1.0"
            features:
              - featureId: ORDER
                description: 受注
                entrypoints:
                  - method: a.b.Order#place(int)
                  - route: /orders
                  - unit: src/export.ts#exportCsv
              - featureId: HELP
                entrypoints:
                  - route: /help
            ignoredRoutes: ["*"]
            excludes: ["**/gen/**"]
            """;

    @Test
    void TypeScriptと共通の定義からJavaの起点だけを読む() throws IOException {
        EntrypointDefinition definition = readOk("entrypoints.yaml", SHARED);
        assertThat(definition.features()).extracting(FeatureDefinition::featureId).containsExactly("HELP", "ORDER");
        assertThat(definition.features().get(0).entrypoints()).isEmpty();
        assertThat(definition.features().get(1).entrypoints())
                .extracting(Object::toString)
                .containsExactly("a.b.Order#place(int)");
        assertThat(definition.excludes()).containsExactly("**/gen/**");
    }

    @Test
    void YAMLとJSONで中身が同じならdigestも同じ() throws IOException {
        String json = """
                {"features": [
                  {"featureId": "HELP", "entrypoints": [{"route": "/help"}]},
                  {"entrypoints": [{"method": "a.b.Order#place(int)"}], "description": "受注", "featureId": "ORDER"}
                ], "excludes": ["**/gen/**"]}
                """;
        assertThat(readOk("e.json", json).digest())
                .startsWith("sha256:")
                .isEqualTo(readOk("e.yaml", SHARED).digest());
        assertThat(readOk("f.yaml", SHARED.replace("place(int)", "place()")).digest())
                .isNotEqualTo(readOk("e.yaml", SHARED).digest());
    }

    @Test
    void 誤りを止めずに集めて行の順に並べる() throws IOException {
        List<InputProblem> problems = readNg("""
                schemaVersion: "2.0"
                features:
                  - featureId: "A B"
                    entrypoints:
                      - method: a.B#run
                      - method: a.B#run
                  - featureId: C
                    routes:
                      - path: /c
                  - featureId: C
                    entrypoints:
                      - method: run
                        route: /x
                """);
        assertThat(problems).extracting(InputProblem::item).containsExactly(
                "schemaVersion",
                "features[0].featureId",
                "features[0].entrypoints[1].method",
                "features[1].entrypoints",
                "features[1].routes",
                "features[2].featureId",
                "features[2].entrypoints[0]");
        assertThat(problems).extracting(InputProblem::line).containsExactly(1, 3, 6, 7, 9, 10, 12);
        assertThat(problems.get(4).fix()).contains("- route: /orders");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "a: &x 1 | アンカー",
        "a: *x | 別名",
        "a: !!str 1 | タグ",
        "<<: {a: 1} | マージキー",
        "a: 1\\na: 2 | 同じキー",
        "a: 1\\n---\\nb: 2 | 2 つめの文書",
        "a: [1 | YAML として読めません",
    })
    void YAMLの使えない書き方を見つける(String text, String reason) throws IOException {
        assertThat(readNg(text.replace("\\n", "\n")))
                .anySatisfy(p -> {
                    assertThat(p.reason()).contains(reason);
                    assertThat(p.line()).isNotNull();
                });
    }

    @Test
    void 深すぎる入れ子とJSONの余分な文字を見つける() throws IOException {
        assertThat(readNg("a: " + "[".repeat(70) + "]".repeat(70)))
                .extracting(InputProblem::reason)
                .containsExactly("入れ子が深すぎます（上限 64 段）。");
        Problems problems = new Problems(null);
        read("x.json", "{\"features\": []}\n{}", problems);
        assertThat(problems.sorted()).anySatisfy(p -> assertThat(p.reason()).contains("余分な文字"));
    }

    @Test
    void Javaの起点が1つもなければ取り違えとみなす() throws IOException {
        assertThat(readNg("features:\n  - featureId: A\n    entrypoints:\n      - route: /a\n"))
                .singleElement()
                .satisfies(p -> assertThat(p.reason()).contains("Java の起点"));
    }

    @Test
    void UTF8でないファイルは最初の行を示して誤りにする() throws IOException {
        Path file = directory.resolve("sjis.yaml");
        Files.write(file, "a: 1\nb: 受注\n".getBytes(java.nio.charset.Charset.forName("Shift_JIS")));
        Problems problems = new Problems(null);
        EntrypointDefinitionReader.read(file, problems);
        assertThat(problems.sorted()).singleElement().satisfies(p -> assertThat(p.line()).isEqualTo(2));
    }

    @Test
    void BOMと空の文書と拡張子() throws IOException {
        Path file = directory.resolve("bom.yaml");
        Files.write(file, ("\uFEFF" + SHARED).getBytes(StandardCharsets.UTF_8));
        Problems problems = new Problems(null);
        assertThat(EntrypointDefinitionReader.read(file, problems)).isNotNull();
        assertThat(readNg("")).singleElement().satisfies(p -> assertThat(p.reason()).isEqualTo("中身がありません。"));
        read("e.csv", "a", problems);
        assertThat(problems.sorted()).singleElement().satisfies(p -> assertThat(p.fix()).contains(".yaml"));
    }

    /** TypeScript 版のテストも同じファイルを読む。 */
    @ParameterizedTest
    @ValueSource(strings = {"accepted", "rejected"})
    void TypeScript版と同じ例を受け付け_同じ例を誤りにする(String directory) throws IOException {
        try (Stream<Path> files = Files.list(Path.of("../testdata/definitions", directory))) {
            assertThat(files).isNotEmpty().allSatisfy(file -> {
                Problems problems = new Problems(null);
                EntrypointDefinitionReader.read(file, problems);
                assertThat(problems.isEmpty()).as("%s %s", file, problems.sorted()).isEqualTo(directory.equals("accepted"));
            });
        }
    }
}
