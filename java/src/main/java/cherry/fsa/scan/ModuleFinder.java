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

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import cherry.fsa.input.InputText;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** ビルド定義のファイルを読むだけで（ビルドは実行せずに）、モジュールのディレクトリを見つける。 */
final class ModuleFinder {

    private final Path root;
    private final List<Diagnostic> diagnostics;
    private final Set<String> modules = new TreeSet<>(Set.of(Module.ROOT));
    private boolean hasBuildDefinition;

    /** @param root 対象ルートの実際のパス */
    ModuleFinder(Path root, List<Diagnostic> diagnostics) {
        this.root = root;
        this.diagnostics = diagnostics;
    }

    boolean hasBuildDefinition() {
        return hasBuildDefinition;
    }

    /** モジュールのパス（辞書順）。ルートを必ず含む。 */
    Set<String> find() {
        if (Files.exists(root.resolve("pom.xml"))) {
            hasBuildDefinition = true;
            maven();
        }
        for (String name : List.of("settings.gradle.kts", "settings.gradle")) {
            if (Files.exists(root.resolve(name))) {
                hasBuildDefinition = true;
                gradle(name);
            }
        }
        return modules;
    }

    private void maven() {
        Deque<Path> queue = new ArrayDeque<>(List.of(root));
        Set<Path> visited = new TreeSet<>(List.of(root));
        while (!queue.isEmpty()) {
            Path directory = queue.remove();
            Path pom = directory.resolve("pom.xml");
            for (MavenPom.ModuleElement element : MavenPom.modules(pom)) {
                Path target = resolve(directory, element.value(), relative(pom), element.line());
                if (target == null) {
                    continue;
                }
                Path module = Files.isRegularFile(target) ? target.getParent() : target;
                if (!Files.isRegularFile(module.resolve("pom.xml"))) {
                    skipped(element.value(), "no pom.xml in the module directory", relative(pom), element.line());
                } else if (visited.add(module)) {
                    modules.add(relative(module));
                    queue.add(module);
                }
            }
        }
    }

    private void gradle(String fileName) {
        byte[] bytes = InputText.readBytes(root.resolve(fileName));
        GradleSettings settings = GradleSettings.parse(InputText.decodeLenient(bytes));
        int invalidAt = InputText.firstInvalidByte(bytes);
        Integer unreadableLine = settings.firstUnreadableLine();
        if (invalidAt >= 0) {
            int invalidLine = InputText.lineOf(bytes, invalidAt);
            unreadableLine = unreadableLine == null ? invalidLine : Math.min(unreadableLine, invalidLine);
        }
        if (unreadableLine != null) {
            diagnostics.add(Diagnostic.warning(
                    DiagnosticKind.MODULE_DETECTION_INCOMPLETE,
                    fileName,
                    unreadableLine,
                    "some includes could not be read (non-literal arguments, includeBuild, includeFlat, projectDir"
                            + " or unreadable bytes); continued with the literal includes only"));
        }
        for (List<String> segments : settings.includes()) {
            // a:b を取り込むと、Gradle は途中の a もプロジェクトにする
            for (int depth = 1; depth <= segments.size(); depth++) {
                String value = String.join("/", segments.subList(0, depth));
                if (modules.contains(value)) {
                    continue;
                }
                Path module = resolve(root, value, fileName, null);
                if (module == null) {
                    break;
                }
                modules.add(relative(module));
            }
        }
    }

    /** ビルド定義に書かれた値を実際のパスにする。使えなければ診断を残して null を返す。 */
    private Path resolve(Path base, String value, String buildFile, Integer line) {
        try {
            Path real = base.resolve(value).toRealPath();
            if (real.startsWith(root)) {
                return real;
            }
        } catch (InvalidPathException e) {
            skipped(value, "not a valid path", buildFile, line);
            return null;
        } catch (IOException e) {
            // ないものとして下で扱う
        }
        skipped(value, "outside the project root or missing", buildFile, line);
        return null;
    }

    private void skipped(String value, String reason, String buildFile, Integer line) {
        diagnostics.add(Diagnostic.warning(
                DiagnosticKind.MODULE_NOT_FOUND,
                buildFile,
                line,
                "module '" + DisplayText.quote(value) + "' was skipped: " + reason));
    }

    private String relative(Path path) {
        return ProjectScanner.relativePath(root, path);
    }
}
