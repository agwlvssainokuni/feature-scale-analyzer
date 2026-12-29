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

package cherry.fsa.graph;

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.symbolsolver.javassistmodel.JavassistFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.CtMethod;
import javassist.NotFoundException;
import javassist.bytecode.AccessFlag;

/** 1 つの依存 JAR の型。壊れたクラスは「見つからない」とみなし、後ろの JAR を探し続けられるようにする。 */
final class JarTypes implements TypeSolver {

    private static final String CLASS_EXTENSION = ".class";
    private static final int MAX_ENTRIES = 100_000;
    private static final long MAX_ENTRY_BYTES = 64L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 1024L * 1024 * 1024;

    private final Path jar;
    private final ClassPool pool = new ClassPool();

    /** 型の名前（入れ子も {@code .} 区切り）から、クラスファイルの名前（入れ子は {@code $} 区切り）を引く表。 */
    private final Map<String, String> classNames = new HashMap<>();

    private final List<Diagnostic> diagnostics;
    private final Set<String> reported = new HashSet<>();
    private TypeSolver parent;

    private JarTypes(Path jar, List<Diagnostic> diagnostics) throws IOException, NotFoundException {
        this.jar = jar;
        this.diagnostics = diagnostics;
        pool.appendClassPath(jar.toAbsolutePath().toString());
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            zip.stream().map(ZipEntry::getName).filter(n -> n.endsWith(CLASS_EXTENSION)).forEach(n -> {
                String className = n.substring(0, n.length() - CLASS_EXTENSION.length()).replace('/', '.');
                classNames.put(className.replace('$', '.'), className);
            });
        }
    }

    /** JAR を確かめて開く。使えなければ診断を残して null を返す。 */
    static JarTypes open(Path jar, List<Diagnostic> diagnostics) {
        try {
            String excess = excess(jar);
            if (excess == null) {
                return new JarTypes(jar, diagnostics);
            }
            skipped(diagnostics, "classpath entry " + name(jar) + " was not used: " + excess);
        } catch (IOException | NotFoundException | RuntimeException e) {
            skipped(
                    diagnostics,
                    "classpath entry " + name(jar) + " cannot be read and was not used: "
                            + e.getClass().getName());
        }
        return null;
    }

    /** 展開した大きさの上限を超えていれば、その理由。書かれている大きさは信じず、実際に読んで数える。 */
    private static String excess(Path jar) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            if (zip.size() > MAX_ENTRIES) {
                return "more than " + MAX_ENTRIES + " entries";
            }
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                long size = 0;
                try (InputStream in = zip.getInputStream(entries.nextElement())) {
                    for (int length = in.read(buffer); length >= 0; length = in.read(buffer)) {
                        size += length;
                        total += length;
                        if (size > MAX_ENTRY_BYTES) {
                            return "an entry expands to more than 64 MB";
                        }
                        if (total > MAX_TOTAL_BYTES) {
                            return "entries expand to more than 1 GB in total";
                        }
                    }
                }
            }
        }
        return null;
    }

    private static String name(Path jar) {
        return DisplayText.quote(jar.toString());
    }

    private static void skipped(List<Diagnostic> diagnostics, String message) {
        diagnostics.add(Diagnostic.warning(DiagnosticKind.CLASSPATH_ENTRY_SKIPPED, null, null, message));
    }

    @Override
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveType(String name) {
        String className = classNames.get(name);
        if (className == null) {
            return SymbolReference.unsolved();
        }
        try {
            CtClass type = pool.get(className);
            removeBridges(type);
            return SymbolReference.solved(JavassistFactory.toTypeDeclaration(type, getRoot()));
        } catch (NotFoundException | RuntimeException e) {
            if (reported.add(name)) {
                skipped(
                        diagnostics,
                        "class " + DisplayText.quote(name) + " in " + name(jar)
                                + " cannot be read and was treated as not found: "
                                + e.getClass().getName());
            }
            return SymbolReference.unsolved();
        }
    }

    /**
     * コンパイラーが足した bridge メソッドを除く。部品はインターフェースの bridge も候補にするので、残すと、元のメソッドと
     * 区別できずに解決に失敗する。しかも候補の順序が決まっていないので、失敗するかどうかが実行ごとに変わる。
     */
    private static void removeBridges(CtClass type) throws NotFoundException {
        for (CtMethod method : type.getDeclaredMethods()) {
            if ((method.getMethodInfo2().getAccessFlags() & AccessFlag.BRIDGE) != 0) {
                type.removeMethod(method);
            }
        }
    }

    @Override
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveTypeInModule(String module, String name) {
        return tryToSolveType(name);
    }

    @Override
    public TypeSolver getParent() {
        return parent;
    }

    @Override
    public void setParent(TypeSolver parent) {
        this.parent = parent;
    }
}
