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

import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 計測で作った構文木からソースの型を引く。同じ名前の型が複数あれば、呼び出し元と同じモジュールのものを選ぶ。 */
final class SourceTypes implements TypeSolver {

    private static final Pattern SOURCE_ROOT = Pattern.compile("(?:^|/)src/[^/]+/java$");

    private record Entry(String module, TypeDeclaration<?> node) {}

    private final Map<String, List<Entry>> entries = new HashMap<>();
    private final Map<String, String> modules = new HashMap<>();
    private final Map<TypeDeclaration<?>, ResolvedReferenceTypeDeclaration> declarations = new IdentityHashMap<>();
    private TypeSolver parent;
    private String currentModule = "";
    private boolean ambiguous;

    SourceTypes(Structure structure) {
        structure.syntaxTrees().forEach((path, unit) -> modules.put(path, moduleOf(path, unit)));
        for (TypeUnit type : structure.types()) {
            if (type.node() instanceof TypeDeclaration<?> node) {
                entries.computeIfAbsent(type.declaredName().replace('$', '.'), k -> new ArrayList<>())
                        .add(new Entry(modules.get(type.relativePath()), node));
            }
        }
    }

    /** パスからパッケージのディレクトリと {@code src/<ソースセット>/java} を除いたもの。 */
    private static String moduleOf(String path, CompilationUnit unit) {
        String directory = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        String packagePath = unit.getPackageDeclaration()
                .map(p -> p.getNameAsString().replace('.', '/'))
                .orElse("");
        if (!packagePath.isEmpty() && ("/" + directory).endsWith("/" + packagePath)) {
            directory = directory.substring(0, Math.max(0, directory.length() - packagePath.length() - 1));
        }
        Matcher root = SOURCE_ROOT.matcher(directory);
        return root.find() ? directory.substring(0, root.start()) : directory;
    }

    String moduleOf(String path) {
        return modules.get(path);
    }

    /** 1 つの式の解決を始める。 */
    void begin(String relativePath) {
        currentModule = modules.get(relativePath);
        ambiguous = false;
    }

    /** {@link #begin} の後に、1 つに決められない名前があったか。 */
    boolean isAmbiguous() {
        return ambiguous;
    }

    /** 解決の結果が呼び出し元のモジュールによって変わる名前か。 */
    boolean dependsOnModule(String name) {
        return entries.getOrDefault(name, List.of()).size() > 1;
    }

    @Override
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveType(String name) {
        List<Entry> found = entries.getOrDefault(name, List.of());
        if (found.size() > 1) {
            found = found.stream().filter(e -> e.module().equals(currentModule)).toList();
            ambiguous |= found.size() != 1;
        }
        if (found.size() != 1) {
            return SymbolReference.unsolved();
        }
        TypeDeclaration<?> node = found.getFirst().node();
        ResolvedReferenceTypeDeclaration declaration = declarations.get(node);
        if (declaration == null) {
            declaration = JavaParserFacade.get(getRoot()).getTypeDeclaration(node);
            declarations.put(node, declaration);
        }
        return SymbolReference.solved(declaration);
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
