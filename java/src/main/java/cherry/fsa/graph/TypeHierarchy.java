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

import cherry.fsa.core.MethodSignature;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeNames;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithTypeParameters;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.TypeParameter;
import com.github.javaparser.ast.type.WildcardType;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedTypeParameterDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** ソースの型の親子と、仮想の呼び出しで実際に動くメソッド。 */
final class TypeHierarchy {

    static final String OBJECT = "java.lang.Object";

    /** 決まらない型。どの型とも一致するとみなす。{@code ?} の後ろに型変数の名前が付くこともある。 */
    static final String UNKNOWN = "?";

    /**
     * 直接の親の型。
     *
     * @param unit ソースの型なら、その型。ソースの外の型なら null
     * @param type 書かれた型。enum 定数の本体の親なら null
     */
    private record Parent(TypeUnit unit, String name, ClassOrInterfaceType type, boolean isSuperclass) {}

    /**
     * ある型から見た祖先と、祖先の型変数に入る型。
     *
     * @param source ソースの祖先（自分を含む）
     * @param external ソースの外の祖先（{@code .} 区切りの名前）
     */
    private record View(Map<TypeUnit, Map<String, String>> source, Map<String, Map<String, String>> external) {}

    /** 上書きを探すメソッド。引数の型は、インスタンスの型から見たものになる。 */
    private record Query(String name, int parameterCount, Function<TypeUnit, List<String>> parametersFrom) {}

    /**
     * 呼び出し先。
     *
     * @param isImplemented 本体のある呼び出し先があるか、無名クラスやラムダ式で実装されうるか
     */
    record Targets(List<MethodSignature> signatures, boolean isImplemented) {}

    /**
     * 受け手の静的な型。どちらも null なら分からない。
     *
     * @param unit ソースの型
     * @param externalName ソースの外の型の名前（{@code .} 区切り）
     */
    record Receiver(TypeUnit unit, String externalName) {
        static final Receiver UNKNOWN = new Receiver(null, null);
    }

    private record SourceKey(TypeUnit start, MethodUnit callee) {}

    private record ExternalKey(Receiver receiver, String callee) {}

    private final Structure structure;
    private final TypeNames names;
    private final TypeResolution resolution;

    private final Map<String, List<TypeUnit>> unitsByName;
    private final Map<String, TypeUnit> unitsByFqcn;
    private final Map<TypeUnit, List<MethodUnit>> methods = new HashMap<>();
    private final Set<String> methodShapes = new HashSet<>();
    private final Map<TypeUnit, List<Parent>> parents = new HashMap<>();
    private final Map<TypeUnit, List<TypeUnit>> children = new HashMap<>();
    private final Set<TypeUnit> anonymouslyExtended = new HashSet<>();
    private boolean hasLambda;

    private final Map<TypeUnit, View> views = new HashMap<>();
    private final Map<SourceKey, Targets> sourceTargets = new HashMap<>();
    private final Map<ExternalKey, List<MethodSignature>> externalTargets = new HashMap<>();
    private Map<String, List<TypeUnit>> unitsByExternalAncestor;

    TypeHierarchy(Structure structure, TypeResolution resolution) {
        this.structure = structure;
        this.names = structure.typeNames();
        this.resolution = resolution;
        unitsByName = structure.types().stream().collect(Collectors.groupingBy(TypeUnit::declaredName));
        unitsByFqcn = structure.types().stream().collect(Collectors.toMap(TypeUnit::fqcn, Function.identity()));
        for (MethodUnit method : structure.methods()) {
            methods.computeIfAbsent(ownerOf(method), k -> new ArrayList<>()).add(method);
            methodShapes.add(shape(
                    method.signature().name(), method.signature().parameterTypes().size()));
        }
        for (TypeUnit type : structure.types()) {
            List<Parent> found = parentsOf(type);
            parents.put(type, found);
            for (Parent parent : found) {
                if (parent.unit() != null) {
                    children.computeIfAbsent(parent.unit(), k -> new ArrayList<>())
                            .add(type);
                }
            }
        }
        structure.syntaxTrees().forEach(this::findUnnamedImplementations);
    }

    private static String shape(String name, int parameterCount) {
        return name + "/" + parameterCount;
    }

    private List<Parent> parentsOf(TypeUnit type) {
        if (type.kind() == TypeUnit.Kind.ENUM_CONSTANT_BODY) {
            return List.of(new Parent(unitsByFqcn.get(type.enclosingType()), type.enclosingType(), null, true));
        }
        List<ClassOrInterfaceType> written =
                switch (type.node()) {
                    case ClassOrInterfaceDeclaration d -> {
                        List<ClassOrInterfaceType> all = new ArrayList<>(d.getExtendedTypes());
                        all.addAll(d.getImplementedTypes());
                        yield all;
                    }
                    case EnumDeclaration d -> d.getImplementedTypes();
                    case RecordDeclaration d -> d.getImplementedTypes();
                    default -> List.of();
                };
        boolean extendsClass = type.node() instanceof ClassOrInterfaceDeclaration d
                && !d.isInterface()
                && !d.getExtendedTypes().isEmpty();
        List<Parent> result = new ArrayList<>();
        for (int i = 0; i < written.size(); i++) {
            String name = type.supertypes().get(i);
            result.add(new Parent(find(name, type.relativePath()), name, written.get(i), extendsClass && i == 0));
        }
        return result;
    }

    /** 無名クラスとローカルの型が継承する型と、ラムダ式の有無を調べる。 */
    private void findUnnamedImplementations(String path, CompilationUnit unit) {
        unit.walk(node -> {
            switch (node) {
                case ObjectCreationExpr creation when creation.getAnonymousClassBody().isPresent() ->
                    extendedAnonymously(creation.getType(), creation, path);
                case LambdaExpr _ -> hasLambda = true;
                case MethodReferenceExpr _ -> hasLambda = true;
                case ClassOrInterfaceDeclaration d when isLocal(d) -> {
                    d.getExtendedTypes().forEach(t -> extendedAnonymously(t, d, path));
                    d.getImplementedTypes().forEach(t -> extendedAnonymously(t, d, path));
                }
                case EnumDeclaration d when isLocal(d) ->
                    d.getImplementedTypes().forEach(t -> extendedAnonymously(t, d, path));
                case RecordDeclaration d when isLocal(d) ->
                    d.getImplementedTypes().forEach(t -> extendedAnonymously(t, d, path));
                default -> {
                    // 実装にならない
                }
            }
        });
    }

    private void extendedAnonymously(ClassOrInterfaceType type, Node context, String path) {
        TypeUnit unit = find(names.erasure(type, context), path);
        if (unit != null && anonymouslyExtended.add(unit)) {
            Deque<TypeUnit> queue = new ArrayDeque<>(List.of(unit));
            while (!queue.isEmpty()) {
                for (Parent parent : parents.get(queue.remove())) {
                    if (parent.unit() != null && anonymouslyExtended.add(parent.unit())) {
                        queue.add(parent.unit());
                    }
                }
            }
        }
    }

    /** 記録した型の宣言か。 */
    boolean isRecorded(Node node) {
        return structure.typeByNode().containsKey(node);
    }

    /** 記録していない（メソッドの中で宣言された）型か。 */
    boolean isLocal(Node typeDeclaration) {
        return !isRecorded(typeDeclaration);
    }

    /** ソースの型を名前で探す。同じ名前の型が複数あれば、同じファイル、同じモジュールのものを先にする。なければ null。 */
    TypeUnit find(String declaredName, String fromPath) {
        List<TypeUnit> found = unitsByName.getOrDefault(declaredName, List.of());
        if (found.size() < 2) {
            return found.isEmpty() ? null : found.getFirst();
        }
        String module = resolution.sourceTypes().moduleOf(fromPath);
        return found.stream()
                .min(Comparator.<TypeUnit>comparingInt(u -> u.relativePath().equals(fromPath)
                                ? 0
                                : resolution
                                                .sourceTypes()
                                                .moduleOf(u.relativePath())
                                                .equals(module)
                                        ? 1
                                        : 2)
                        .thenComparing(TypeUnit::relativePath)
                        .thenComparing(TypeUnit::fqcn))
                .get();
    }

    /** 解決した型の宣言がソースの記録した型なら、その型。違えば null。 */
    TypeUnit unitOf(ResolvedReferenceTypeDeclaration declaration) {
        return declaration.toAst().map(structure.typeByNode()::get).orElse(null);
    }

    TypeUnit ownerOf(MethodUnit method) {
        return structure.typeByNode().get(method.node().getParentNode().orElseThrow());
    }

    List<MethodUnit> methodsOf(TypeUnit type) {
        return methods.getOrDefault(type, List.of());
    }

    /** 書かれたコンストラクタ（コンパクトコンストラクタを含む）。 */
    List<MethodUnit> constructorsOf(TypeUnit type) {
        return methodsOf(type).stream()
                .filter(m -> m.signature().isConstructor())
                .toList();
    }

    /** ソースにある親のクラス。なければ null。 */
    TypeUnit superclassOf(TypeUnit type) {
        return parents.get(type).stream()
                .filter(Parent::isSuperclass)
                .map(Parent::unit)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    // ---- 仮想の呼び出し ----

    /** ソースのメソッドへの呼び出しの呼び出し先。 */
    Targets dispatch(TypeUnit receiver, MethodUnit callee) {
        TypeUnit owner = ownerOf(callee);
        if (!isVirtual(callee, owner)) {
            return new Targets(List.of(callee.signature()), true);
        }
        TypeUnit start = receiver != null && view(receiver).source().containsKey(owner) ? receiver : owner;
        SourceKey key = new SourceKey(start, callee);
        Targets known = sourceTargets.get(key);
        if (known == null) {
            Query query = new Query(
                    callee.signature().name(),
                    callee.signature().parameterTypes().size(),
                    from -> parameters(callee, view(from).source().get(owner)));
            Set<MethodSignature> targets = running(start, withDescendants(start), query);
            boolean implemented = !targets.isEmpty() || mayBeUnnamed(start) || mayBeUnnamed(owner);
            if (isAbstract(callee)) {
                targets.add(callee.signature());
            }
            known = new Targets(List.copyOf(targets), implemented);
            sourceTargets.put(key, known);
        }
        return known;
    }

    /** ソースの外のメソッドへの呼び出しで、ソースの上書きが動きうるなら、その呼び出し先。なければ空。 */
    List<MethodSignature> dispatchExternal(Receiver receiver, ResolvedMethodDeclaration callee) {
        String declaring = callee.declaringType().getQualifiedName();
        Receiver start = receiver.equals(Receiver.UNKNOWN) ? new Receiver(null, declaring) : receiver;
        if (OBJECT.equals(start.externalName())
                || !methodShapes.contains(shape(callee.getName(), callee.getNumberOfParams()))) {
            return List.of();
        }
        Collection<TypeUnit> instances = start.unit() != null
                ? withDescendants(start.unit())
                : unitsInheriting(start.externalName());
        if (instances.isEmpty()) {
            return List.of();
        }
        ExternalKey key = new ExternalKey(start, callee.getQualifiedSignature());
        List<MethodSignature> known = externalTargets.get(key);
        if (known == null) {
            List<ResolvedType> types = callee.formalParameterTypes();
            Query query = new Query(callee.getName(), types.size(), from -> {
                Map<String, String> bindings = view(from).external().getOrDefault(declaring, Map.of());
                return types.stream().map(type -> render(type, bindings)).toList();
            });
            known = List.copyOf(running(start.unit(), instances, query));
            externalTargets.put(key, known);
        }
        return known;
    }

    private Set<MethodSignature> running(TypeUnit start, Collection<TypeUnit> instances, Query query) {
        Set<MethodSignature> result = new TreeSet<>();
        for (TypeUnit instance : instances) {
            MethodUnit method = running(instance, instance.equals(start), query);
            if (method != null) {
                result.add(method.signature());
            }
        }
        return result;
    }

    /** その型のインスタンスで実際に動くメソッド。ソースになければ null。 */
    private MethodUnit running(TypeUnit instance, boolean isStart, Query query) {
        if (instance.isInterface() && !isStart) {
            return null;
        }
        List<String> parameters = query.parametersFrom().apply(instance);
        Set<TypeUnit> visited = new HashSet<>();
        for (TypeUnit type = instance; type != null && visited.add(type); type = superclassOf(type)) {
            MethodUnit method = overriding(type, instance, query.name(), parameters);
            if (method != null) {
                return isAbstract(method) ? null : method;
            }
        }
        // 自分と親のクラスが実装するインターフェースの default メソッドのうち、最も具体的なもの
        Map<TypeUnit, MethodUnit> defaults = new LinkedHashMap<>();
        for (TypeUnit ancestor : view(instance).source().keySet()) {
            if (ancestor.isInterface() && !ancestor.equals(instance)) {
                MethodUnit method = overriding(ancestor, instance, query.name(), parameters);
                if (method != null && method.hasBody()) {
                    defaults.put(ancestor, method);
                }
            }
        }
        return defaults.entrySet().stream()
                .filter(e -> defaults.keySet().stream()
                        .noneMatch(other -> !other.equals(e.getKey())
                                && view(other).source().containsKey(e.getKey())))
                .map(Map.Entry::getValue)
                .min(Comparator.comparing(MethodUnit::signature))
                .orElse(null);
    }

    /** type が宣言したメソッドのうち、instance から見て同じ引数を持つもの。型がはっきり一致するものを先にする。なければ null。 */
    private MethodUnit overriding(TypeUnit type, TypeUnit instance, String name, List<String> parameters) {
        MethodUnit best = null;
        int bestScore = -1;
        for (MethodUnit method : methodsOf(type)) {
            if (method.kind() == MethodUnit.Kind.METHOD
                    && method.signature().name().equals(name)
                    && method.signature().parameterTypes().size() == parameters.size()
                    && !method.isStatic()
                    && !((MethodDeclaration) method.node()).isPrivate()) {
                int score = matchScore(parameters, parameters(method, view(instance).source().get(type)));
                if (score > bestScore) {
                    best = method;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    /** すべての引数が一致すれば、はっきり一致した数。一致しなければ -1。 */
    private static int matchScore(List<String> left, List<String> right) {
        int score = 0;
        for (int i = 0; i < left.size(); i++) {
            if (left.get(i).equals(right.get(i))) {
                score++;
            } else if (!left.get(i).startsWith(UNKNOWN) && !right.get(i).startsWith(UNKNOWN)) {
                return -1;
            }
        }
        return score;
    }

    private static boolean isVirtual(MethodUnit method, TypeUnit owner) {
        return method.kind() == MethodUnit.Kind.METHOD
                && !method.isStatic()
                && method.node() instanceof MethodDeclaration declaration
                && !declaration.isPrivate()
                && !declaration.isFinal()
                && !isFinal(owner);
    }

    private static boolean isFinal(TypeUnit type) {
        return switch (type.node()) {
            case ClassOrInterfaceDeclaration declaration -> declaration.isFinal();
            case RecordDeclaration _ -> true;
            case EnumDeclaration declaration ->
                declaration.getEntries().stream()
                        .allMatch(constant -> constant.getClassBody().isEmpty());
            default -> false;
        };
    }

    static boolean isAbstract(MethodUnit method) {
        return method.kind() == MethodUnit.Kind.METHOD
                && !method.hasBody()
                && !method.isStatic()
                && !((MethodDeclaration) method.node()).isNative();
    }

    /** 名前のない実装（無名クラス・ローカルクラス・ラムダ式）がありうる型か。その中身は、作った場所のメソッドからたどられる。 */
    private boolean mayBeUnnamed(TypeUnit type) {
        return anonymouslyExtended.contains(type)
                || (hasLambda
                        && type.kind() == TypeUnit.Kind.INTERFACE
                        && methodsOf(type).stream()
                                        .filter(TypeHierarchy::isAbstract)
                                        .count()
                                == 1);
    }

    private Collection<TypeUnit> withDescendants(TypeUnit type) {
        Set<TypeUnit> result = new LinkedHashSet<>(List.of(type));
        Deque<TypeUnit> queue = new ArrayDeque<>(result);
        while (!queue.isEmpty()) {
            for (TypeUnit child : children.getOrDefault(queue.remove(), List.of())) {
                if (result.add(child)) {
                    queue.add(child);
                }
            }
        }
        return result;
    }

    private List<TypeUnit> unitsInheriting(String externalName) {
        if (unitsByExternalAncestor == null) {
            unitsByExternalAncestor = new HashMap<>();
            for (TypeUnit type : structure.types()) {
                for (String ancestor : view(type).external().keySet()) {
                    unitsByExternalAncestor
                            .computeIfAbsent(ancestor, k -> new ArrayList<>())
                            .add(type);
                }
            }
        }
        return unitsByExternalAncestor.getOrDefault(externalName, List.of());
    }

    /** 型 from の値を、型 to の変数に渡せるか（同じ型か、祖先か）。どちらも {@code $} 区切りの名前。 */
    boolean isSubtype(String from, String to, String fromPath) {
        if (from.equals(to) || to.equals(OBJECT)) {
            return true;
        }
        String dotted = to.replace('$', '.');
        TypeUnit unit = find(from, fromPath);
        if (unit != null) {
            View view = view(unit);
            return view.external().containsKey(dotted)
                    || view.source().keySet().stream()
                            .anyMatch(u -> u.declaredName().equals(to));
        }
        Map<String, Map<String, String>> ancestors = new LinkedHashMap<>();
        resolution.find(from).ifPresent(declaration -> addAncestors(declaration, Map.of(), ancestors));
        return ancestors.containsKey(dotted);
    }

    // ---- 型引数の当てはめ ----

    private View view(TypeUnit type) {
        View known = views.get(type);
        if (known != null) {
            return known;
        }
        View view = new View(new LinkedHashMap<>(), new LinkedHashMap<>());
        Map<String, String> own = new HashMap<>();
        typeParametersOf(type).forEach(p -> own.put(p.getNameAsString(), UNKNOWN + p.getNameAsString()));
        view.source().put(type, own);
        Deque<TypeUnit> queue = new ArrayDeque<>(List.of(type));
        while (!queue.isEmpty()) {
            TypeUnit current = queue.remove();
            Map<String, String> bindings = view.source().get(current);
            for (Parent parent : parents.get(current)) {
                List<String> arguments = arguments(parent, current, bindings);
                if (parent.unit() == null) {
                    addExternal(parent.name(), arguments, view.external());
                } else if (!view.source().containsKey(parent.unit())) {
                    List<String> parameters = typeParametersOf(parent.unit()).stream()
                            .map(TypeParameter::getNameAsString)
                            .toList();
                    view.source().put(parent.unit(), bind(parameters, arguments));
                    queue.add(parent.unit());
                }
            }
        }
        view.external().putIfAbsent(OBJECT, Map.of());
        views.put(type, view);
        return view;
    }

    private static List<TypeParameter> typeParametersOf(TypeUnit type) {
        return type.node() instanceof NodeWithTypeParameters<?> generic ? generic.getTypeParameters() : List.of();
    }

    private List<String> arguments(Parent parent, TypeUnit child, Map<String, String> bindings) {
        if (parent.type() == null) {
            return List.of();
        }
        return parent.type()
                .getTypeArguments()
                .map(types -> types.stream()
                        .map(type -> render(type, child.node(), child.node(), bindings))
                        .toList())
                .orElse(List.of());
    }

    /** 型引数の数が合わない（書かれていない）ときは、何も決まらない。 */
    private static Map<String, String> bind(List<String> parameters, List<String> arguments) {
        Map<String, String> bindings = new HashMap<>();
        if (parameters.size() == arguments.size()) {
            for (int i = 0; i < parameters.size(); i++) {
                bindings.put(parameters.get(i), arguments.get(i));
            }
        }
        return bindings;
    }

    private void addExternal(String name, List<String> arguments, Map<String, Map<String, String>> result) {
        Optional<ResolvedReferenceTypeDeclaration> declaration = resolution.find(name);
        if (declaration.isEmpty()) {
            result.putIfAbsent(name.replace('$', '.'), Map.of());
            return;
        }
        List<String> parameters = declaration.get().getTypeParameters().stream()
                .map(ResolvedTypeParameterDeclaration::getName)
                .toList();
        Map<String, String> bindings = bind(parameters, arguments);
        if (result.putIfAbsent(declaration.get().getQualifiedName(), bindings) == null) {
            addAncestors(declaration.get(), bindings, result);
        }
    }

    private void addAncestors(
            ResolvedReferenceTypeDeclaration type,
            Map<String, String> bindings,
            Map<String, Map<String, String>> result) {
        List<ResolvedReferenceType> ancestors;
        try {
            ancestors = type.getAncestors(true);
        } catch (RuntimeException e) {
            // 親の型が依存 JAR にないとき。分かったところまでを使う
            return;
        }
        for (ResolvedReferenceType ancestor : ancestors) {
            Map<String, String> ancestorBindings = new HashMap<>();
            ancestor.getTypeParametersMap().forEach(p -> ancestorBindings.put(p.a.getName(), render(p.b, bindings)));
            if (result.putIfAbsent(ancestor.getQualifiedName(), ancestorBindings) == null) {
                ancestor.getTypeDeclaration().ifPresent(d -> addAncestors(d, ancestorBindings, result));
            }
        }
    }

    /** メソッドの引数の型に、宣言した型の型変数を当てはめて、型引数を消したもの。 */
    private List<String> parameters(MethodUnit method, Map<String, String> bindings) {
        Node owner = method.node().getParentNode().orElseThrow();
        return ((MethodDeclaration) method.node())
                .getParameters().stream()
                        .map(p -> {
                            String type = render(p.getType(), method.node(), owner, bindings);
                            return p.isVarArgs() ? arrayOf(type) : type;
                        })
                        .toList();
    }

    private String render(Type type, Node context, Node owner, Map<String, String> bindings) {
        return switch (type) {
            case ArrayType array -> arrayOf(render(array.getComponentType(), context, owner, bindings));
            case WildcardType _ -> UNKNOWN;
            case ClassOrInterfaceType reference -> {
                TypeParameter variable = TypeNames.findTypeVariable(reference, context);
                if (variable == null) {
                    yield names.erasure(reference, context);
                }
                Node declaredOn = variable.getParentNode().orElseThrow();
                if (declaredOn == owner) {
                    yield bindings.getOrDefault(variable.getNameAsString(), UNKNOWN);
                }
                yield variable.getTypeBound().isEmpty()
                        ? OBJECT
                        : render(variable.getTypeBound().get(0), declaredOn, owner, bindings);
            }
            default -> type.asString();
        };
    }

    private String render(ResolvedType type, Map<String, String> bindings) {
        if (type.isTypeVariable()) {
            ResolvedTypeParameterDeclaration variable = type.asTypeParameter();
            return variable.declaredOnType() ? bindings.getOrDefault(variable.getName(), UNKNOWN) : UNKNOWN;
        }
        if (type.isArray()) {
            return arrayOf(render(type.asArrayType().getComponentType(), bindings));
        }
        return erasedName(type);
    }

    private static String arrayOf(String component) {
        return component.startsWith(UNKNOWN) ? UNKNOWN : component + "[]";
    }

    /** 型引数を消した名前（入れ子は {@code $} 区切り）。名前で表せない型は {@link #UNKNOWN}。 */
    String erasedName(ResolvedType type) {
        if (type.isPrimitive()) {
            return type.describe();
        }
        if (type.isArray()) {
            return arrayOf(erasedName(type.asArrayType().getComponentType()));
        }
        if (type.isReferenceType()) {
            return type.asReferenceType()
                    .getTypeDeclaration()
                    .map(this::nameOf)
                    .orElse(type.asReferenceType().getQualifiedName());
        }
        return UNKNOWN;
    }

    private String nameOf(ResolvedReferenceTypeDeclaration declaration) {
        TypeUnit unit = unitOf(declaration);
        if (unit != null) {
            return unit.declaredName();
        }
        String className = declaration.getClassName().replace('.', '$');
        String packageName = declaration.getPackageName();
        return packageName == null || packageName.isEmpty() ? className : packageName + "." + className;
    }
}
