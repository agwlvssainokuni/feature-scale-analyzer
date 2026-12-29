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
import cherry.fsa.measure.Structure;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.cache.Cache;
import com.github.javaparser.resolution.cache.CacheStats;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/** 1 回の解析の間だけ使う、型の解決の部品。閉じると、構文木と静的な表に何も残さない。 */
final class TypeResolution implements AutoCloseable {

    static {
        // クラスを読むたびに JAR を閉じ、JAR の本数だけファイルを開いたままにしない
        javassist.ClassPool.cacheOpenedJarFile = false;
    }

    private final SourceTypes sourceTypes;
    private final CombinedTypeSolver solver;
    private final JavaParserFacade facade;
    private final List<CompilationUnit> attached = new ArrayList<>();

    TypeResolution(Structure structure, List<Path> classpath, List<Diagnostic> diagnostics) {
        sourceTypes = new SourceTypes(structure);
        List<TypeSolver> solvers = new ArrayList<>();
        solvers.add(sourceTypes);
        solvers.add(new ReflectionTypeSolver(new JdkTypeNames()));
        for (Path jar : classpath) {
            JarTypes types = JarTypes.open(jar, diagnostics);
            if (types != null) {
                solvers.add(types);
            }
        }
        solver = new CombinedTypeSolver(
                CombinedTypeSolver.ExceptionHandlers.IGNORE_NONE, solvers, new NameCache(sourceTypes::dependsOnModule));
        facade = JavaParserFacade.get(solver);
        JavaSymbolSolver symbolSolver = new JavaSymbolSolver(solver);
        try {
            // 部品の一部は、渡した TypeSolver ではなく構文木に付いた SymbolResolver を使って解決する
            for (CompilationUnit unit : structure.syntaxTrees().values()) {
                if (unit.containsData(Node.SYMBOL_RESOLVER_KEY)) {
                    throw new IllegalStateException("a symbol resolver of another analysis is still attached");
                }
                unit.setData(Node.SYMBOL_RESOLVER_KEY, symbolSolver);
                attached.add(unit);
            }
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    JavaParserFacade facade() {
        return facade;
    }

    SourceTypes sourceTypes() {
        return sourceTypes;
    }

    /** ソース・JDK・依存 JAR から、FQCN（入れ子は {@code $} 区切り）の型を探す。 */
    Optional<ResolvedReferenceTypeDeclaration> find(String fqcn) {
        SymbolReference<ResolvedReferenceTypeDeclaration> found = solver.tryToSolveType(fqcn.replace('$', '.'));
        return found.isSolved() ? found.getDeclaration() : Optional.empty();
    }

    @Override
    public void close() {
        try {
            attached.forEach(unit -> unit.removeData(Node.SYMBOL_RESOLVER_KEY));
        } finally {
            JavaParserFacade.clearInstances();
        }
    }

    /** 見つからなかったことも含めて、解析の間ずっと覚えておく表。既定の表は弱参照なので、同じ名前を何度も解き直してしまう。 */
    private static final class NameCache implements Cache<String, SymbolReference<ResolvedReferenceTypeDeclaration>> {

        private final Map<String, SymbolReference<ResolvedReferenceTypeDeclaration>> values = new HashMap<>();
        private final Predicate<String> uncacheable;

        NameCache(Predicate<String> uncacheable) {
            this.uncacheable = uncacheable;
        }

        @Override
        public void put(String key, SymbolReference<ResolvedReferenceTypeDeclaration> value) {
            if (!uncacheable.test(key)) {
                values.put(key, value);
            }
        }

        @Override
        public Optional<SymbolReference<ResolvedReferenceTypeDeclaration>> get(String key) {
            return Optional.ofNullable(values.get(key));
        }

        @Override
        public void remove(String key) {
            values.remove(key);
        }

        @Override
        public void removeAll() {
            values.clear();
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public long size() {
            return values.size();
        }

        @Override
        public boolean isEmpty() {
            return values.isEmpty();
        }

        @Override
        public CacheStats stats() {
            throw new UnsupportedOperationException();
        }
    }
}
