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

import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.TypeUse;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeNames;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithSimpleName;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * メソッドが 1 つもないファイルの型を、どのメソッドが使うかを集める。
 *
 * <p>成分だけの record や enum、定数だけの型には、呼び出しをたどっても届かない。型の名前を書いたところで使うとみなして、
 * 行の行き先を決められるようにする。{@link cherry.fsa.measure.DeepStack} のスレッドの上で動かす。
 */
public final class TypeUseCollector {

    private final Structure structure;
    private final TypeNames names;
    private final Map<String, TypeUnit> typesByName = new HashMap<>();
    private final Set<String> simpleNames = new HashSet<>();
    /** 型ごとの、その型に書いたメソッド。 */
    private final Map<TypeUnit, Set<MethodUnit>> ownMethods = new HashMap<>();
    /** 型ごとの、その名前を中に書いたメソッド。 */
    private final Map<TypeUnit, Set<MethodUnit>> methodsNaming = new HashMap<>();
    /** 型ごとの、その名前をメソッドの外（成分・フィールド・親の型など）に書いた型。 */
    private final Map<TypeUnit, Set<TypeUnit>> typesNaming = new HashMap<>();

    private TypeUseCollector(Structure structure) {
        this.structure = structure;
        this.names = structure.typeNames();
    }

    /** @return ファイルとシグネチャの順 */
    public static List<TypeUse> collect(Structure structure) {
        return new TypeUseCollector(structure).collect();
    }

    private List<TypeUse> collect() {
        Set<String> withMethods =
                structure.methods().stream().map(MethodUnit::relativePath).collect(Collectors.toSet());
        Map<String, List<TypeUnit>> targets = structure.types().stream()
                .filter(type -> !withMethods.contains(type.relativePath()))
                .collect(Collectors.groupingBy(TypeUnit::relativePath, TreeMap::new, Collectors.toList()));
        if (targets.isEmpty()) {
            return List.of();
        }
        for (TypeUnit type : structure.types()) {
            // 重なりを区別した型は、名前を書いても指せない
            if (type.fqcn().equals(type.declaredName())) {
                typesByName.put(type.fqcn(), type);
                simpleNames.add(((NodeWithSimpleName<?>) type.node()).getNameAsString());
            }
        }
        structure.methodByNode().forEach((node, method) -> add(ownMethods, declaringType(node), method));
        structure.syntaxTrees().values().forEach(this::collectNames);

        List<TypeUse> uses = new ArrayList<>();
        targets.forEach((path, types) -> users(types).stream()
                .map(user -> new TypeUse(path, user.signature()))
                .forEach(uses::add));
        return List.copyOf(uses);
    }

    /**
     * 型を使うメソッド。メソッドの外に書いた名前は、書いた行の持ち主が使うとみなす。書いた型にメソッドがあれば、そのメソッドが
     * 持ち主で、なければ、その型を使うところまでたどる。
     *
     * <p>メソッドのある型をさらにたどらないのは、フィールドでつながるサービスを通して、使っていない機能にまで広がるため。
     */
    private Set<MethodUnit> users(List<TypeUnit> types) {
        Set<MethodUnit> users = new TreeSet<>(Comparator.comparing(MethodUnit::signature));
        Set<TypeUnit> seen = new HashSet<>(types);
        Deque<TypeUnit> rest = new ArrayDeque<>(types);
        while (!rest.isEmpty()) {
            TypeUnit type = rest.remove();
            Set<MethodUnit> own = ownMethods.getOrDefault(type, Set.of());
            if (own.isEmpty()) {
                users.addAll(methodsNaming.getOrDefault(type, Set.of()));
                typesNaming.getOrDefault(type, Set.of()).stream()
                        .filter(seen::add)
                        .forEach(rest::add);
            } else {
                users.addAll(own);
            }
        }
        return users;
    }

    private TypeUnit declaringType(Node member) {
        return structure.typeByNode().get(member.getParentNode().orElseThrow());
    }

    // ---- 名前を書いたところ ----

    private void collectNames(CompilationUnit unit) {
        Map<String, TypeUnit> staticImports = staticImports(unit);
        for (TypeDeclaration<?> declaration : unit.getTypes()) {
            declaration.walk(Node.TreeTraversal.PREORDER, node -> {
                TypeUnit named =
                        switch (node) {
                            case ClassOrInterfaceType type -> typeOf(type);
                            case AnnotationExpr annotation -> typeOf(annotation.getNameAsString(), annotation);
                            case NameExpr name -> typeOf(name, staticImports);
                            default -> null;
                        };
                if (named != null) {
                    addUser(named, node);
                }
            });
        }
    }

    private void addUser(TypeUnit named, Node place) {
        for (Node n = place; n != null; n = n.getParentNode().orElse(null)) {
            MethodUnit method = structure.methodByNode().get(n);
            if (method != null) {
                add(methodsNaming, named, method);
                return;
            }
            TypeUnit type = structure.typeByNode().get(n);
            // enum の定数の本体は、名前で使われることがないので、enum のものとする
            if (type != null && type.kind() != TypeUnit.Kind.ENUM_CONSTANT_BODY) {
                add(typesNaming, named, type);
                return;
            }
        }
    }

    private static <T> void add(Map<TypeUnit, Set<T>> map, TypeUnit type, T user) {
        map.computeIfAbsent(type, key -> new HashSet<>()).add(user);
    }

    private TypeUnit typeOf(ClassOrInterfaceType type) {
        boolean isScope = type.getParentNode()
                .filter(parent -> parent instanceof ClassOrInterfaceType inner
                        && inner.getScope().filter(scope -> scope == type).isPresent())
                .isPresent();
        // Outer.Inner が使うのは Inner だけ
        return isScope || TypeNames.findTypeVariable(type, type) != null
                ? null
                : typeOf(type.getNameWithScope(), type);
    }

    private TypeUnit typeOf(String written, Node place) {
        return simpleNames.contains(written.substring(written.lastIndexOf('.') + 1))
                ? typesByName.get(names.resolve(written, place))
                : null;
    }

    /** {@code Status.ACTIVE}・{@code Outer.Inner.VALUE} のように、式の先頭に書いた型。static import した定数なら、その型。 */
    private TypeUnit typeOf(NameExpr head, Map<String, TypeUnit> staticImports) {
        String written = head.getNameAsString();
        TypeUnit found = typeOf(written, head);
        if (found == null && staticImports.containsKey(written)) {
            return staticImports.get(written);
        }
        StringBuilder qualified = new StringBuilder(written);
        for (Node n = head;
                n.getParentNode().orElse(null) instanceof FieldAccessExpr access && access.getScope() == n;
                n = access) {
            String name = access.getNameAsString();
            TypeUnit next = typesByName.get(
                    found == null ? qualified.append('.').append(name).toString() : found.fqcn() + "$" + name);
            if (found != null && next == null) {
                break;
            }
            found = next;
        }
        return found;
    }

    /** static import した名前ごとの、それを宣言した型。 */
    private Map<String, TypeUnit> staticImports(CompilationUnit unit) {
        Map<String, TypeUnit> imports = new HashMap<>();
        for (ImportDeclaration declaration : unit.getImports()) {
            if (!declaration.isStatic()) {
                continue;
            }
            String written = declaration.getNameAsString();
            if (declaration.isAsterisk()) {
                TypeUnit type = typeOf(written, unit);
                if (type != null) {
                    constants(type).forEach(name -> imports.putIfAbsent(name, type));
                }
            } else {
                int dot = written.lastIndexOf('.');
                TypeUnit type = dot < 0 ? null : typeOf(written.substring(0, dot), unit);
                if (type != null) {
                    imports.put(written.substring(dot + 1), type);
                }
            }
        }
        return imports;
    }

    private static List<String> constants(TypeUnit type) {
        List<String> constants = new ArrayList<>();
        if (type.node() instanceof TypeDeclaration<?> declaration) {
            declaration.getFields().forEach(field -> field.getVariables()
                    .forEach(variable -> constants.add(variable.getNameAsString())));
        }
        if (type.node() instanceof EnumDeclaration enumeration) {
            enumeration.getEntries().forEach(entry -> constants.add(entry.getNameAsString()));
        }
        return constants;
    }
}
