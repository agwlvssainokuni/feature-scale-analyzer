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
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.InputException;
import cherry.fsa.core.InputProblem;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.Settings.Origin;
import cherry.fsa.input.SettingsResolver.Arguments;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsResolverTest {

    @TempDir
    Path directory;

    private Settings resolve(Arguments arguments, Key... required) {
        return SettingsResolver.resolve(arguments, List.of(required), directory)
                .settings()
                .withDefaults(directory);
    }

    private List<InputProblem> problems(Arguments arguments, Key... required) {
        return catchThrowableOfType(InputException.class, () -> resolve(arguments, required))
                .problems();
    }

    @Test
    void 引数_設定ファイル_既定値の順に決める() throws IOException {
        Path sub = Files.createDirectories(directory.resolve("conf"));
        Files.writeString(sub.resolve("fsa.yaml"), """
                projectRoot: ../target
                format: [md, json]
                allocation: CALL_COUNT
                rulesetVersion: 2.10
                includeTests: true
                exclude: ["a/**"]
                lang: ~
                """);
        Settings settings = resolve(new Arguments()
                .put(Key.CONFIG, "conf/fsa.yaml")
                .put(Key.FORMAT, "csv, md,csv")
                .put(Key.EXCLUDE, List.of("b/**")));
        Path root = directory.toAbsolutePath().normalize();
        assertThat(settings.path(Key.PROJECT_ROOT)).isEqualTo(root.resolve("target"));
        assertThat(settings.path(Key.OUTPUT_DIR)).isEqualTo(root.resolve("fsa-out"));
        assertThat(settings.formats()).containsExactly(Format.CSV, Format.MD);
        assertThat(settings.allocation()).isEqualTo(AllocationMode.CALL_COUNT);
        assertThat(settings.rulesetVersion()).isEqualTo("2.10");
        assertThat(settings.includeTests()).isTrue();
        assertThat(settings.strings(Key.EXCLUDE)).containsExactly("b/**");
        assertThat(settings.origin(Key.EXCLUDE)).isEqualTo(Origin.ARGUMENT);
        assertThat(settings.origin(Key.ALLOCATION)).isEqualTo(Origin.CONFIG);
        assertThat(settings.origin(Key.LANG)).isEqualTo(Origin.DEFAULT);
        assertThat(settings.plainValue(Key.FORMAT)).isEqualTo(List.of("csv", "md"));
    }

    @Test
    void 設定ファイルの誤りを先に並べ_引数の誤りと合わせて示す() throws IOException {
        Files.writeString(directory.resolve("fsa.yaml"), """
                lang: fr
                unknown: 1
                includeTests: "yes"
                format: md
                """);
        List<InputProblem> problems = problems(
                new Arguments()
                        .put(Key.CONFIG, "fsa.yaml")
                        .put(Key.ALLOCATION, "equal_reach")
                        .put(Key.EXCLUDE, List.of("a**")),
                Key.PROJECT_ROOT);
        assertThat(problems)
                .extracting(InputProblem::item)
                .containsExactly("unknown", "includeTests", "format", "lang", "--project-root", "--allocation",
                        "--exclude");
        assertThat(problems.get(4).fix()).contains("projectRoot: <対象ルート>");
    }

    @Test
    void 空の形式と空のパスは誤り() {
        assertThat(problems(new Arguments().put(Key.FORMAT, "jsonl,").put(Key.PLATFORM, "")))
                .extracting(InputProblem::item)
                .containsExactly("--platform", "--format");
    }

    @Test
    void 依存JARのディレクトリを名前の順に広げ_重なりを除く() throws IOException {
        Path lib = Files.createDirectories(directory.resolve("lib"));
        Path empty = Files.createDirectories(directory.resolve("empty"));
        Files.createDirectories(lib.resolve("sub"));
        for (String name : List.of("b.jar", "a.JAR", "note.txt", "sub/c.jar")) {
            Files.writeString(lib.resolve(name), "x");
        }
        SettingsResolver.Resolved resolved = SettingsResolver.resolve(
                new Arguments().put(Key.CLASSPATH, List.of("lib" + File.pathSeparator + "lib/b.jar", "empty")),
                List.of(),
                directory);
        assertThat(resolved.settings().classpath())
                .extracting(p -> p.getFileName().toString())
                .containsExactly("a.JAR", "b.jar");
        assertThat(resolved.diagnostics()).singleElement().satisfies(d -> assertThat(d.message())
                .contains(empty.getFileName().toString()));
        assertThat(problems(new Arguments().put(Key.CLASSPATH, List.of("lib/note.txt", "none.jar"))))
                .hasSize(2);
    }
}
