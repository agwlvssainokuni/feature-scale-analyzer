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

package cherry.fsa.scan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.InputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectScannerTest {

    @TempDir
    Path root;

    private void write(String path, String text) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private void java(String... paths) throws IOException {
        for (String path : paths) {
            write(path, "class X {}\n");
        }
    }

    private ScanResult scan(List<String> modules, List<String> excludeModules, List<String> excludes, boolean tests) {
        return ProjectScanner.scan(new ProjectScanner.Request(root, modules, excludeModules, excludes, tests));
    }

    private ScanResult scan() {
        return scan(List.of(), List.of(), List.of(), false);
    }

    private static List<String> paths(ScanResult result) {
        return result.files().stream().map(SourceFile::relativePath).toList();
    }

    private static List<DiagnosticKind> kinds(ScanResult result) {
        return result.diagnostics().stream().map(Diagnostic::kind).toList();
    }

    @Test
    void ビルド定義がなければルートを1つのモジュールとする() throws IOException {
        java("src/main/java/a/B.java", "src/test/java/a/BTest.java", "src/integrationTest/java/C.java", "test/D.java");
        ScanResult result = scan();
        assertThat(result.modules()).containsExactly(new Module(".", false));
        assertThat(paths(result)).containsExactly("src/main/java/a/B.java", "test/D.java");
        assertThat(kinds(result)).containsExactly(DiagnosticKind.SINGLE_MODULE);
        assertThat(paths(scan(List.of(), List.of(), List.of(), true))).hasSize(4);
    }

    @Test
    void Mavenの入れ子のモジュールをたどる() throws IOException {
        write("pom.xml", """
                <project>
                  <modules>
                    <module>core</module>
                    <module>app/pom.xml</module>
                    <module>none</module>
                    <module>../outside</module>
                  </modules>
                  <profiles><profile><modules><module>ignored</module></modules></profile></profiles>
                </project>
                """);
        write("core/pom.xml", "<project/>");
        write("app/pom.xml", "<project><modules><module>web</module><module>..</module></modules></project>");
        write("app/web/pom.xml", "<project/>");
        java("core/src/main/java/A.java", "app/src/main/java/B.java", "app/web/src/main/java/C.java", "src/D.java");
        ScanResult result = scan();
        assertThat(result.modules()).extracting(Module::path).containsExactly(".", "app", "app/web", "core");
        assertThat(result.files()).extracting(SourceFile::module).containsExactly("app", "app/web", "core", ".");
        assertThat(result.diagnostics())
                .extracting(d -> d.kind() + " " + d.relativePath() + ":" + d.line())
                .containsExactly("MODULE_NOT_FOUND pom.xml:5", "MODULE_NOT_FOUND pom.xml:6");

        assertThat(paths(scan(List.of("app"), List.of("app/web"), List.of(), false)))
                .containsExactly("app/src/main/java/B.java");
        assertThatThrownBy(() -> scan(List.of("ap"), List.of(), List.of(), false))
                .isInstanceOf(InputException.class);
    }

    @Test
    void 外部の実体を含むpomは入力の誤りにする() throws IOException {
        write("pom.xml", "<!DOCTYPE p [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><project>&x;</project>");
        assertThatThrownBy(this::scan).isInstanceOf(InputException.class);
    }

    @Test
    void Gradleのincludeを文字列の引数だけ拾う() throws IOException {
        write("settings.gradle.kts", """
                // include("commented")
                rootProject.name = "x"
                include(
                    "core", // include("no")
                    ":app:web",
                )
                include("missing")
                """);
        write("settings.gradle", """
                include 'a1',
                    'a2'; include 'a3'
                def n = 'v'
                include "p-$n", 'a4'
                """);
        java("core/A.java", "app/web/B.java", "a1/C.java", "a2/D.java", "a3/E.java", "a4/F.java");
        ScanResult result = scan();
        assertThat(result.modules())
                .extracting(Module::path)
                .containsExactly(".", "a1", "a2", "a3", "a4", "app", "app/web", "core");
        assertThat(result.diagnostics())
                .extracting(d -> d.kind() + " " + d.relativePath() + ":" + d.line())
                .containsExactly("MODULE_NOT_FOUND settings.gradle.kts:null", "MODULE_DETECTION_INCOMPLETE settings.gradle:4");
    }

    @Test
    void 除外と記号リンク() throws IOException {
        java("src/a/A.java", "src/build/B.java", "build/gen/C.java", "src/gen/D.java");
        Files.createSymbolicLink(root.resolve("src/loop"), root.resolve("src"));
        Files.createSymbolicLink(root.resolve("src/broken"), root.resolve("none"));
        Files.createSymbolicLink(root.resolve("src/out"), root.toAbsolutePath().getParent());
        Files.createSymbolicLink(root.resolve("src/Link.java"), root.resolve("src/a/A.java"));
        ScanResult result = scan(List.of(), List.of(), List.of("**/gen/**"), false);
        assertThat(paths(result)).containsExactly("src/Link.java", "src/build/B.java");
        assertThat(result.diagnostics())
                .extracting(d -> d.kind() + " " + d.relativePath())
                .containsExactly(
                        "SINGLE_MODULE null",
                        "SYMLINK_SKIPPED src/broken",
                        "SYMLINK_SKIPPED src/loop",
                        "SYMLINK_SKIPPED src/out");
    }

    @Test
    void ビルドの出力先だけを外し_同じ名前のパッケージは数える() throws IOException {
        java(
                "src/main/java/a/target/A.java",
                "src/main/java/a/build/x/B.java",
                "target/generated/C.java",
                "build/D.java",
                "vendor/x/target/E.java",
                "vendor/y/src/F.java",
                "vendor/y/build/G.java",
                "plain/target/H.java");
        Files.writeString(root.resolve("vendor/x/pom.xml"), "<project/>");
        ScanResult result = scan();
        assertThat(paths(result))
                .containsExactly(
                        "plain/target/H.java",
                        "src/main/java/a/build/x/B.java",
                        "src/main/java/a/target/A.java",
                        "vendor/y/src/F.java");
        assertThat(result.diagnostics())
                .extracting(d -> d.kind() + " " + d.relativePath())
                .containsExactly(
                        "SINGLE_MODULE null",
                        "EXCLUDED_BY_DEFAULT vendor/x/target",
                        "EXCLUDED_BY_DEFAULT vendor/y/build");
    }
}
