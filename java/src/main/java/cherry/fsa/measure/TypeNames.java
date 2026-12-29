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

package cherry.fsa.measure;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.nodeTypes.NodeWithTypeParameters;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.TypeParameter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * ソースに書かれた型の名前を FQCN にする。
 *
 * <p>依存 JAR は使わず、ソースの型と実行中の JDK だけで決める。シグネチャは定義ファイルと出力の鍵なので、依存 JAR を渡すかどうかで変わってはならない。
 */
public final class TypeNames {

    static final String OBJECT = "java.lang.Object";

    private final Set<String> sourceTypes;
    private final Map<String, Boolean> jdkTypes = new HashMap<>();

    /** @param sourceTypes ソースの型の FQCN（ローカルの型も {@code 外側の型$名前} で含む） */
    TypeNames(Set<String> sourceTypes) {
        this.sourceTypes = sourceTypes;
    }

    /** 宣言の FQCN。ローカルの型は、いちばん近い外側の型の入れ子とみなす。 */
    public static String declaredName(TypeDeclaration<?> type) {
        String outer = enclosingTypeName(type);
        String name = type.getNameAsString();
        if (outer != null) {
            return outer + "$" + name;
        }
        return type.findCompilationUnit()
                .flatMap(CompilationUnit::getPackageDeclaration)
                .map(p -> p.getNameAsString() + "." + name)
                .orElse(name);
    }

    /** 本体を持つ enum 定数の、型としての名前。 */
    static String constantBodyName(EnumConstantDeclaration constant) {
        return enclosingTypeName(constant) + "$" + constant.getNameAsString();
    }

    /** 節を囲むいちばん近い型（本体を持つ enum 定数を含む）の名前。なければ null。 */
    static String enclosingTypeName(Node node) {
        for (Node n = node.getParentNode().orElse(null); n != null; n = n.getParentNode().orElse(null)) {
            if (n instanceof TypeDeclaration<?> type) {
                return declaredName(type);
            }
            if (n instanceof EnumConstantDeclaration constant && !constant.getClassBody().isEmpty()) {
                return constantBodyName(constant);
            }
        }
        return null;
    }

    /** 型引数を消した名前。型変数は最初の上限にし、配列は {@code []} を付ける。 */
    public String erasure(Type type, Node context) {
        return switch (type) {
            case ArrayType array -> erasure(array.getComponentType(), context) + "[]";
            case ClassOrInterfaceType reference -> {
                TypeParameter variable = findTypeVariable(reference, context);
                yield variable != null ? bound(variable) : resolve(reference.getNameWithScope(), context);
            }
            default -> type.asString();
        };
    }

    private String bound(TypeParameter variable) {
        return variable.getTypeBound().isEmpty()
                ? OBJECT
                : erasure(variable.getTypeBound().get(0), variable.getParentNode().orElse(variable));
    }

    /** 型変数の使用なら、その宣言。違えば null。 */
    public static TypeParameter findTypeVariable(ClassOrInterfaceType type, Node context) {
        if (type.getScope().isPresent()) {
            return null;
        }
        String name = type.getNameAsString();
        for (Node n = context; n != null; n = n.getParentNode().orElse(null)) {
            if (n instanceof NodeWithTypeParameters<?> generic) {
                for (TypeParameter parameter : generic.getTypeParameters()) {
                    if (parameter.getNameAsString().equals(name)) {
                        return parameter;
                    }
                }
            }
        }
        return null;
    }

    /** 書かれた名前（{@code .} 区切り）を、context の場所から見た FQCN にする。決まらなければ書かれたまま。 */
    public String resolve(String written, Node context) {
        int dot = written.indexOf('.');
        String head = dot < 0 ? written : written.substring(0, dot);
        String found = resolveSimple(head, context);
        if (found != null) {
            return dot < 0 ? found : found + "$" + written.substring(dot + 1).replace('.', '$');
        }
        return withNestedSeparators(written);
    }

    private String resolveSimple(String name, Node context) {
        for (Node n = context; n != null; n = n.getParentNode().orElse(null)) {
            String enclosing = null;
            if (n instanceof TypeDeclaration<?> type) {
                enclosing = declaredName(type);
                if (type.getNameAsString().equals(name)) {
                    return enclosing;
                }
            } else if (n instanceof EnumConstantDeclaration constant
                    && !constant.getClassBody().isEmpty()) {
                enclosing = constantBodyName(constant);
            }
            if (enclosing != null && sourceTypes.contains(enclosing + "$" + name)) {
                return enclosing + "$" + name;
            }
        }
        Optional<CompilationUnit> unit = context.findCompilationUnit();
        return unit.map(cu -> resolveInFile(name, cu)).orElse(null);
    }

    private String resolveInFile(String name, CompilationUnit unit) {
        String prefix =
                unit.getPackageDeclaration().map(p -> p.getNameAsString() + ".").orElse("");
        if (unit.getTypes().stream().anyMatch(type -> type.getNameAsString().equals(name))) {
            return prefix + name;
        }
        List<ImportDeclaration> imports =
                unit.getImports().stream().filter(i -> !i.isStatic()).toList();
        for (ImportDeclaration declaration : imports) {
            if (!declaration.isAsterisk() && declaration.getName().getIdentifier().equals(name)) {
                return withNestedSeparators(declaration.getNameAsString());
            }
        }
        if (sourceTypes.contains(prefix + name)) {
            return prefix + name;
        }
        if (isJdkType("java.lang." + name)) {
            return "java.lang." + name;
        }
        List<String> candidates = imports.stream()
                .filter(ImportDeclaration::isAsterisk)
                .map(i -> withNestedSeparators(i.getNameAsString() + "." + name))
                .toList();
        for (String candidate : candidates) {
            if (sourceTypes.contains(candidate)) {
                return candidate;
            }
        }
        // 依存 JAR の型は確かめられないので、行き先が 1 つしかないときだけ、そこにあるとみなす（JDK の型も同じに扱う）。
        // 変数やパッケージの名前を型と取り違えないよう、大文字で始まるものに限る
        return candidates.size() == 1 && Character.isUpperCase(name.codePointAt(0)) ? candidates.getFirst() : null;
    }

    /** {@code .} でつないだ名前が入れ子の型を指していれば、入れ子の区切りを {@code $} にする。 */
    private String withNestedSeparators(String dotted) {
        String name = dotted;
        while (true) {
            if (sourceTypes.contains(name) || isJdkType(name)) {
                return name;
            }
            int dot = name.lastIndexOf('.');
            if (dot < 0) {
                return dotted;
            }
            name = name.substring(0, dot) + "$" + name.substring(dot + 1);
        }
    }

    public boolean isSourceType(String fqcn) {
        return sourceTypes.contains(fqcn);
    }

    /** 実行中の JDK にある型か。クラスの初期化はしない。 */
    public boolean isJdkType(String fqcn) {
        return fqcn.indexOf('.') > 0 && jdkTypes.computeIfAbsent(fqcn, TypeNames::existsInJdk);
    }

    private static boolean existsInJdk(String fqcn) {
        try {
            Class.forName(fqcn, false, ClassLoader.getPlatformClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }
}
