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
import cherry.fsa.core.Glob;
import cherry.fsa.core.InputException;
import cherry.fsa.core.InputProblem;
import cherry.fsa.core.InternalException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** 対象ルートから、モジュールと計測の対象のソースファイルを見つける。 */
public final class ProjectScanner {

    /** ビルドの出力先の名前（Gradle と Maven の既定）。 */
    private static final Set<String> BUILD_OUTPUTS = Set.of("build", "target");

    /** これがあるディレクトリは、モジュールとして見つからなくてもプロジェクトとみなす。 */
    private static final List<String> PROJECT_MARKS =
            List.of("pom.xml", "build.gradle.kts", "build.gradle", "settings.gradle.kts", "settings.gradle", "src");

    /**
     * 走査の指定。
     *
     * @param modules 対象にするモジュール。空ならすべて
     * @param excludes 外す glob
     */
    public record Request(
            Path projectRoot,
            List<String> modules,
            List<String> excludeModules,
            List<String> excludes,
            boolean includeTests) {}

    private final Request request;
    private final Path root;
    private final List<Glob> excludes;
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private final List<SourceFile> files = new ArrayList<>();
    private final Set<Path> visitedFiles = new HashSet<>();
    private List<Module> modules = List.of();

    private ProjectScanner(Request request, Path root) {
        this.request = request;
        this.root = root;
        this.excludes = request.excludes().stream().map(Glob::parse).toList();
    }

    public static ScanResult scan(Request request) {
        Path given = request.projectRoot();
        if (!Files.isDirectory(given) || !Files.isReadable(given)) {
            throw new InputException(
                    null,
                    null,
                    "--project-root",
                    "対象ルート「" + DisplayText.quote(given.toString()) + "」が、読めるディレクトリではありません。",
                    "解析するプロジェクトのディレクトリを指定してください。");
        }
        try {
            return new ProjectScanner(request, given.toRealPath()).scan();
        } catch (IOException e) {
            throw new InternalException("cannot scan the project root", e);
        }
    }

    private ScanResult scan() {
        ModuleFinder finder = new ModuleFinder(root, diagnostics);
        modules = select(finder.find());
        if (modules.size() == 1) {
            diagnostics.add(Diagnostic.info(
                    DiagnosticKind.SINGLE_MODULE,
                    null,
                    null,
                    (finder.hasBuildDefinition()
                                    ? "the build definition declares no submodules"
                                    : "no build definition (pom.xml, settings.gradle(.kts)) was found")
                            + "; the project root was treated as a single module"));
        }
        Set<Path> ancestors = new HashSet<>(Set.of(root));
        visit(root, "", ancestors);
        files.sort(Comparator.comparing(SourceFile::relativePath));
        return new ScanResult(modules, List.copyOf(files), finder.hasBuildDefinition(), List.copyOf(diagnostics));
    }

    /** {@code --module}・{@code --exclude-module} を当てはめる。 */
    private List<Module> select(Set<String> found) {
        List<InputProblem> problems = new ArrayList<>();
        checkNames("--module", request.modules(), found, problems);
        checkNames("--exclude-module", request.excludeModules(), found, problems);
        if (!problems.isEmpty()) {
            throw new InputException(problems);
        }
        return found.stream()
                .map(path -> {
                    boolean chosen = request.modules().isEmpty()
                            || request.modules().stream().anyMatch(m -> Module.contains(m, path));
                    boolean dropped = request.excludeModules().stream().anyMatch(m -> Module.contains(m, path));
                    return new Module(path, !chosen || dropped);
                })
                .toList();
    }

    private static void checkNames(
            String option, List<String> names, Set<String> found, List<InputProblem> problems) {
        for (String name : names) {
            if (!found.contains(name)) {
                problems.add(new InputProblem(
                        null,
                        null,
                        option,
                        "モジュール「" + DisplayText.quote(name) + "」が見つかりません。",
                        "見つかったモジュールの中から指定してください：" + DisplayText.quote(String.join("、", found))));
            }
        }
    }

    private void visit(Path directory, String relative, Set<Path> visited) {
        List<Path> children;
        try (Stream<Path> list = Files.list(directory)) {
            children = list.sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            // 読めないディレクトリは、記号リンクと同じく辿らなかったことを残して続ける
            skippedLink(relative, "directory cannot be read: " + e.getClass().getSimpleName());
            return;
        }
        for (Path child : children) {
            String name = child.getFileName().toString();
            String childPath = relative.isEmpty() ? name : relative + "/" + name;
            Path real = realPath(child, childPath);
            if (real == null) {
                continue;
            }
            if (Files.isDirectory(real)) {
                if (isExcludedDirectory(child, childPath)) {
                    continue;
                }
                if (visited.add(real)) {
                    visit(child, childPath, visited);
                } else {
                    skippedLink(childPath, "symbolic link cycle");
                }
            } else if (name.endsWith(".java") && Files.isRegularFile(real)) {
                addFile(child, childPath, real);
            }
        }
    }

    /** 記号リンクなら、対象ルートの中を指すときだけ実際のパスにする。辿らないものは null。 */
    private Path realPath(Path path, String relative) {
        if (!Files.isSymbolicLink(path)) {
            return path;
        }
        try {
            Path real = path.toRealPath();
            if (real.startsWith(root)) {
                return real;
            }
            skippedLink(relative, "symbolic link points outside the project root");
        } catch (IOException e) {
            skippedLink(relative, "broken symbolic link: " + e.getClass().getSimpleName());
        }
        return null;
    }

    private void skippedLink(String relative, String message) {
        diagnostics.add(Diagnostic.info(DiagnosticKind.SYMLINK_SKIPPED, relative, null, message));
    }

    private boolean isExcludedDirectory(Path directory, String relative) {
        if (matches(excludes, relative)) {
            return true;
        }
        return isBuildOutput(directory, relative) || (!request.includeTests() && isTest(relative + "/"));
    }

    /** ビルドの出力先か。同じ名前のパッケージを外さないように、プロジェクトのディレクトリの直下にあるものだけとする。 */
    private boolean isBuildOutput(Path directory, String relative) {
        int slash = relative.lastIndexOf('/');
        if (!BUILD_OUTPUTS.contains(relative.substring(slash + 1))) {
            return false;
        }
        String parent = slash < 0 ? Module.ROOT : relative.substring(0, slash);
        if (modules.stream().anyMatch(m -> m.path().equals(parent))) {
            return true;
        }
        if (PROJECT_MARKS.stream().noneMatch(mark -> Files.exists(directory.resolveSibling(mark)))) {
            return false;
        }
        if (containsJava(directory)) {
            diagnostics.add(Diagnostic.info(
                    DiagnosticKind.EXCLUDED_BY_DEFAULT,
                    relative,
                    null,
                    "a directory with .java files was excluded as the build output of a project"
                            + " that is not a known module"));
        }
        return true;
    }

    private static boolean containsJava(Path directory) {
        try (Stream<Path> tree = Files.walk(directory)) {
            return tree.anyMatch(p -> p.toString().endsWith(".java") && Files.isRegularFile(p));
        } catch (IOException | java.io.UncheckedIOException e) {
            return false;
        }
    }

    private void addFile(Path path, String relative, Path real) {
        Module module = Module.ownerOf(relative, modules);
        if (module.excluded()
                || matches(excludes, relative)
                || (!request.includeTests() && isTest(relative))) {
            return;
        }
        try {
            if (visitedFiles.add(real.toRealPath())) {
                files.add(new SourceFile(relative, path, module.path()));
            }
        } catch (IOException e) {
            // 列挙の途中で消えたファイル。読むときに解析不可として残す
            files.add(new SourceFile(relative, path, module.path()));
        }
    }

    /** モジュールの {@code src/<名前>/} の下で、名前が test で始まるか Test で終わるものをテストのコードとする。 */
    private boolean isTest(String relative) {
        String module = Module.ownerOf(relative, modules).path();
        String inModule = module.equals(Module.ROOT) ? relative : relative.substring(module.length() + 1);
        String[] segments = inModule.split("/", -1);
        return segments.length > 2
                && segments[0].equals("src")
                && (segments[1].startsWith("test") || segments[1].endsWith("Test"));
    }

    private static boolean matches(List<Glob> globs, String relative) {
        return globs.stream().anyMatch(glob -> glob.matches(relative));
    }

    static String relativePath(Path root, Path path) {
        String relative = root.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
        return relative.isEmpty() ? Module.ROOT : relative;
    }
}
