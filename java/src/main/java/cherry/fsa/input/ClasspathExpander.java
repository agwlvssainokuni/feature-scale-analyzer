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

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/** 依存 JAR の指定（JAR か、JAR を置いたディレクトリ）を、JAR の並びに広げる。 */
final class ClasspathExpander {

    private static final int MAX_JARS = 1_000;
    private static final long MAX_TOTAL_BYTES = 4L * 1024 * 1024 * 1024;

    private final List<Diagnostic> diagnostics;
    private final BiConsumer<String, String> problem;

    private ClasspathExpander(List<Diagnostic> diagnostics, BiConsumer<String, String> problem) {
        this.diagnostics = diagnostics;
        this.problem = problem;
    }

    /** @param problem 入力の誤りの受け口（理由、直し方） */
    static List<Path> expand(List<Path> paths, List<Diagnostic> diagnostics, BiConsumer<String, String> problem) {
        return new ClasspathExpander(diagnostics, problem).expand(paths);
    }

    private List<Path> expand(List<Path> paths) {
        List<Path> jars = new ArrayList<>();
        Set<Path> seen = new HashSet<>();
        long totalBytes = 0;
        for (Path path : paths) {
            for (Path jar : jarsOf(path)) {
                try {
                    if (seen.add(jar.toRealPath())) {
                        jars.add(jar);
                        totalBytes += Files.size(jar);
                    }
                } catch (IOException e) {
                    problem.accept(
                            "依存 JAR「" + DisplayText.quote(jar.toString()) + "」を読めません（"
                                    + e.getClass().getSimpleName() + "）。",
                            "ファイルの権限を確かめてください。");
                }
            }
        }
        if (jars.size() > MAX_JARS || totalBytes > MAX_TOTAL_BYTES) {
            problem.accept("依存 JAR が多すぎます（上限は 1,000 本、合計 4 GB）。", "型の解決に要る JAR だけを指定してください。");
        }
        return List.copyOf(jars);
    }

    private List<Path> jarsOf(Path path) {
        String shown = "依存 JAR のパス「" + DisplayText.quote(path.toString()) + "」";
        if (Files.isDirectory(path)) {
            return jarsIn(path);
        }
        if (!Files.exists(path)) {
            problem.accept(shown + "がありません。", "ある JAR か、JAR を置いたディレクトリを指定してください。");
        } else if (!Files.isRegularFile(path) || !isJarName(path)) {
            problem.accept(shown + "が JAR ではありません。", "名前が .jar で終わるファイルか、JAR を置いたディレクトリを指定してください。");
        } else {
            return List.of(path);
        }
        return List.of();
    }

    private List<Path> jarsIn(Path directory) {
        List<Path> jars = new ArrayList<>();
        String shown = DisplayText.quote(directory.toString());
        try (Stream<Path> children = Files.list(directory)) {
            Path real = directory.toRealPath();
            for (Path jar : children.filter(ClasspathExpander::isJarName)
                    .filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList()) {
                if (jar.toRealPath().startsWith(real)) {
                    jars.add(jar);
                } else {
                    diagnostics.add(Diagnostic.warning(
                            DiagnosticKind.CLASSPATH_ENTRY_SKIPPED,
                            null,
                            null,
                            "symbolic link " + DisplayText.quote(jar.toString())
                                    + " points outside the classpath directory and was not read"));
                }
            }
        } catch (IOException e) {
            diagnostics.add(Diagnostic.warning(
                    DiagnosticKind.CLASSPATH_EMPTY_DIRECTORY,
                    null,
                    null,
                    "cannot list the classpath directory " + shown + ": "
                            + e.getClass().getSimpleName()));
            return List.of();
        }
        if (jars.isEmpty()) {
            diagnostics.add(Diagnostic.warning(
                    DiagnosticKind.CLASSPATH_EMPTY_DIRECTORY,
                    null,
                    null,
                    "no .jar file directly under the classpath directory " + shown));
        }
        return jars;
    }

    private static boolean isJarName(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }
}
