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
import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.graph.TypeHierarchy.Receiver;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeNames;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.TypeExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.resolution.UnsolvedSymbolException;
import com.github.javaparser.resolution.declarations.ResolvedConstructorDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodLikeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.logic.FunctionalInterfaceLogic;
import com.github.javaparser.resolution.logic.MethodResolutionLogic;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.resolution.types.parametrization.ResolvedTypeParametersMap;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 呼び出しの式 1 つから、呼び出し先を決める。 */
final class CallResolver {

    /** 決めた結果。 */
    sealed interface Outcome {

        /** @param isImplemented false なら、本体のある呼び出し先がない */
        record Calls(List<MethodSignature> targets, boolean isImplemented) implements Outcome {
            static Calls one(MethodSignature target) {
                return new Calls(List.of(target), true);
            }
        }

        /** ソースの外への呼び出し。 */
        record External() implements Outcome {}

        /** 記録しない呼び出し（ローカルの型のメンバーなど）。 */
        record Ignored() implements Outcome {}

        /** @param detail 診断の文にだけ添える詳細。なければ null */
        record Unresolved(UnresolvedReason reason, String detail) implements Outcome {}
    }

    private static final Outcome EXTERNAL = new Outcome.External();
    private static final Outcome IGNORED = new Outcome.Ignored();

    /** 実行時に決まる呼び出し。変えるときは、ルールのバージョンも改める。 */
    private static final Set<String> DYNAMIC = Set.of(
            "java.lang.reflect.Method.invoke",
            "java.lang.reflect.Constructor.newInstance",
            "java.lang.Class.newInstance",
            "java.lang.Class.forName",
            "java.lang.invoke.MethodHandle.invoke",
            "java.lang.invoke.MethodHandle.invokeExact",
            "java.lang.invoke.MethodHandle.invokeWithArguments");

    private static final Map<String, String> UNBOXED = Map.of(
            "java.lang.Boolean", "boolean",
            "java.lang.Byte", "byte",
            "java.lang.Character", "char",
            "java.lang.Short", "short",
            "java.lang.Integer", "int",
            "java.lang.Long", "long",
            "java.lang.Float", "float",
            "java.lang.Double", "double");

    private final Structure structure;
    private final TypeNames names;
    private final TypeResolution resolution;
    private final JavaParserFacade facade;
    private final TypeHierarchy hierarchy;
    private final SyntheticMethods synthetic;
    private final NameBasedResolver fallback;

    CallResolver(
            Structure structure, TypeResolution resolution, TypeHierarchy hierarchy, SyntheticMethods synthetic) {
        this.structure = structure;
        this.names = structure.typeNames();
        this.resolution = resolution;
        this.facade = resolution.facade();
        this.hierarchy = hierarchy;
        this.synthetic = synthetic;
        this.fallback = new NameBasedResolver(names, hierarchy, resolution);
    }

    Outcome resolve(CallExpression call) {
        resolution.sourceTypes().begin(call.relativePath());
        return switch (call.kind()) {
            case ENUM_CONSTANT -> enumConstant(call);
            case IMPLICIT_SUPER -> implicitSuper(call);
            case RESOURCE_CLOSE -> resourceClose(call);
            case METHOD_CALL -> methodCall(call, (MethodCallExpr) call.node());
            case CREATION -> creation(call, (ObjectCreationExpr) call.node());
            case DELEGATION -> delegation(call, (ExplicitConstructorInvocationStmt) call.node());
            case METHOD_REFERENCE -> {
                MethodReferenceExpr reference = (MethodReferenceExpr) call.node();
                yield reference.getIdentifier().equals("new")
                        ? constructorReference(call, reference)
                        : methodReference(call, reference);
            }
        };
    }

    // ---- 部品での解決 ----

    @FunctionalInterface
    private interface Solving {
        SymbolReference<? extends ResolvedMethodLikeDeclaration> solve();
    }

    /**
     * 部品で宣言を探した結果。
     *
     * @param declaration 見つからなければ null
     * @param failure 部品が投げた例外。なければ null
     */
    private record Solved(ResolvedMethodLikeDeclaration declaration, Throwable failure) {}

    private static Solved solve(Solving solving) {
        try {
            SymbolReference<? extends ResolvedMethodLikeDeclaration> found = solving.solve();
            return new Solved(found.isSolved() ? found.getCorrespondingDeclaration() : null, null);
        } catch (RuntimeException | StackOverflowError e) {
            return new Solved(null, e);
        }
    }

    private static Outcome resolverError(Throwable cause) {
        String name = cause.getClass().getSimpleName();
        return unresolved(
                UnresolvedReason.RESOLVER_ERROR, name.isEmpty() ? cause.getClass().getName() : name);
    }

    private static Outcome unresolved(UnresolvedReason reason, String detail) {
        return new Outcome.Unresolved(reason, detail);
    }

    private static Outcome unresolved(UnresolvedReason reason) {
        return new Outcome.Unresolved(reason, null);
    }

    /** 宣言が決まった後の処理。部品がここで失敗しても、その式だけを未解決にする。 */
    private interface Classifying {
        Outcome classify();
    }

    private static Outcome guarded(Classifying classifying) {
        try {
            return classifying.classify();
        } catch (RuntimeException | StackOverflowError e) {
            return resolverError(e);
        }
    }

    /** 部品で決まらなかった式を、自前の解決の結果と合わせて決める。 */
    private Outcome fallback(CallExpression call, Solved solved, NameBasedResolver.Result result) {
        if (result.callee() != null) {
            return targets(null, result.callee());
        }
        if (solved.failure() != null && !(solved.failure() instanceof UnsolvedSymbolException)) {
            return resolverError(solved.failure());
        }
        if (result.reason() == UnresolvedReason.RECEIVER_UNKNOWN
                && call.node() instanceof MethodCallExpr method
                && isReceiverResolvable(method.getScope().orElseThrow())) {
            if (fallback.hasMissingArgument(method, call.owner())) {
                return unresolved(UnresolvedReason.NOT_IN_SOURCE);
            }
            return solved.failure() != null
                    ? resolverError(solved.failure())
                    : unresolved(UnresolvedReason.RESOLVER_ERROR);
        }
        return unresolved(result.reason());
    }

    private boolean isReceiverResolvable(Expression scope) {
        if (typeOf(scope) != null) {
            return true;
        }
        return scope instanceof MethodCallExpr inner
                && solve(() -> facade.solve(inner)).declaration() != null;
    }

    /** 式の型。分からなければ null。 */
    private ResolvedType typeOf(Expression expression) {
        try {
            return facade.getType(expression);
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    // ---- メソッドの呼び出し ----

    private Outcome methodCall(CallExpression call, MethodCallExpr expression) {
        Solved solved = solve(() -> facade.solve(expression));
        if (solved.declaration() instanceof ResolvedMethodDeclaration method) {
            return guarded(() -> classify(
                    method,
                    expression.getScope().orElse(null) instanceof SuperExpr,
                    () -> receiverOf(expression, call.owner())));
        }
        if (solved.failure() instanceof StackOverflowError e) {
            return resolverError(e);
        }
        if (resolution.sourceTypes().isAmbiguous()) {
            return unresolved(UnresolvedReason.AMBIGUOUS);
        }
        return fallback(call, solved, fallback.call(expression, call.owner()));
    }

    private Outcome methodReference(CallExpression call, MethodReferenceExpr reference) {
        Solved solved = solve(() -> facade.solve(reference));
        if (solved.declaration() instanceof ResolvedMethodDeclaration method) {
            return guarded(() -> classify(method, reference.getScope() instanceof SuperExpr, () -> Receiver.UNKNOWN));
        }
        if (solved.failure() instanceof StackOverflowError e) {
            return resolverError(e);
        }
        boolean receiverKnown =
                switch (reference.getScope()) {
                    case ThisExpr _ -> true;
                    case SuperExpr _ -> true;
                    case TypeExpr _ -> true;
                    case NameExpr name ->
                        names.isSourceType(names.resolve(name.getNameAsString(), name));
                    default -> false;
                };
        return unresolved(
                receiverKnown || resolution.sourceTypes().isAmbiguous()
                        ? UnresolvedReason.AMBIGUOUS
                        : UnresolvedReason.RECEIVER_UNKNOWN);
    }

    @FunctionalInterface
    private interface ReceiverSupplier {
        Receiver get();
    }

    private Outcome classify(ResolvedMethodDeclaration method, boolean viaSuper, ReceiverSupplier receiver) {
        // record の暗黙の読み出しは、メソッドの宣言ではなく成分の節を持つ
        Optional<Node> written = method.toAst().filter(MethodDeclaration.class::isInstance);
        if (written.isPresent()) {
            MethodUnit unit = structure.methodByNode().get(written.get());
            if (unit == null) {
                return IGNORED;
            }
            return viaSuper
                    ? Outcome.Calls.one(unit.signature())
                    : targets(unit.isStatic() ? null : receiver.get().unit(), unit);
        }
        ResolvedReferenceTypeDeclaration declaring = method.declaringType();
        if (isLocalType(declaring)) {
            return IGNORED;
        }
        TypeUnit declaringUnit = hierarchy.unitOf(declaring);
        if (declaringUnit != null) {
            // 部品は、書かれた読み出しのある record でも、暗黙の読み出しの方を返すことがある
            return hierarchy.methodsOf(declaringUnit).stream()
                    .filter(m -> declaringUnit.kind() == TypeUnit.Kind.RECORD
                            && m.signature().parameterTypes().isEmpty()
                            && m.signature().name().equals(method.getName()))
                    .findFirst()
                    .<Outcome>map(accessor -> Outcome.Calls.one(accessor.signature()))
                    .orElse(EXTERNAL);
        }
        if (DYNAMIC.contains(declaring.getQualifiedName() + "." + method.getName())) {
            return unresolved(UnresolvedReason.DYNAMIC);
        }
        boolean isPrivate = method.accessSpecifier() == com.github.javaparser.ast.AccessSpecifier.PRIVATE;
        if (viaSuper || method.isStatic() || isPrivate) {
            return EXTERNAL;
        }
        List<MethodSignature> targets = hierarchy.dispatchExternal(receiver.get(), method);
        return targets.isEmpty() ? EXTERNAL : new Outcome.Calls(targets, true);
    }

    private Outcome targets(TypeUnit receiver, MethodUnit callee) {
        TypeHierarchy.Targets targets = hierarchy.dispatch(receiver, callee);
        return new Outcome.Calls(targets.signatures(), targets.isImplemented());
    }

    /** ソースにあるが、記録していない型（ローカルの型・無名クラス）か。 */
    private boolean isLocalType(ResolvedReferenceTypeDeclaration type) {
        return type.toAst().filter(hierarchy::isLocal).isPresent();
    }

    private Receiver receiverOf(MethodCallExpr expression, TypeUnit owner) {
        Expression scope = expression.getScope().orElse(null);
        if (scope == null || (scope instanceof ThisExpr self && self.getTypeName().isEmpty())) {
            return new Receiver(owner, null);
        }
        return receiverOf(typeOf(scope));
    }

    private Receiver receiverOf(ResolvedType type) {
        ResolvedType erased = erased(type);
        if (erased == null || !erased.isReferenceType()) {
            return Receiver.UNKNOWN;
        }
        ResolvedReferenceTypeDeclaration declaration =
                erased.asReferenceType().getTypeDeclaration().orElse(null);
        if (declaration == null || isLocalType(declaration)) {
            return Receiver.UNKNOWN;
        }
        TypeUnit unit = hierarchy.unitOf(declaration);
        return unit != null ? new Receiver(unit, null) : new Receiver(null, declaration.getQualifiedName());
    }

    /** 型変数とワイルドカードを、上限の型にする。 */
    private static ResolvedType erased(ResolvedType type) {
        if (type == null) {
            return null;
        }
        if (type.isConstraint()) {
            return erased(type.asConstraintType().getBound());
        }
        if (type.isWildcard()) {
            return type.asWildcard().isExtends() ? erased(type.asWildcard().getBoundedType()) : type.erasure();
        }
        return type.isTypeVariable() ? type.erasure() : type;
    }

    // ---- 資源の close() ----

    private Outcome resourceClose(CallExpression call) {
        ResolvedType type;
        try {
            type = erased(resourceType(call.node()));
        } catch (UnsolvedSymbolException e) {
            return unresolved(
                    resolution.sourceTypes().isAmbiguous()
                            ? UnresolvedReason.AMBIGUOUS
                            : UnresolvedReason.NOT_IN_SOURCE);
        } catch (RuntimeException | StackOverflowError e) {
            return resolverError(e);
        }
        if (!type.isReferenceType()
                || type.asReferenceType().getTypeDeclaration().isEmpty()) {
            return unresolved(UnresolvedReason.RECEIVER_UNKNOWN);
        }
        return guarded(() -> {
            SymbolReference<ResolvedMethodDeclaration> close = MethodResolutionLogic.solveMethodInType(
                    type.asReferenceType().getTypeDeclaration().get(), "close", List.of());
            return close.isSolved()
                    ? classify(close.getCorrespondingDeclaration(), false, () -> receiverOf(type))
                    : unresolved(UnresolvedReason.NOT_IN_SOURCE);
        });
    }

    private ResolvedType resourceType(Node resource) {
        if (resource instanceof VariableDeclarationExpr declaration) {
            VariableDeclarator variable = declaration.getVariable(0);
            return variable.getType().isVarType()
                    ? facade.getType(variable.getInitializer().orElseThrow())
                    : facade.convertToUsage(variable.getType());
        }
        return facade.getType(resource);
    }

    // ---- コンストラクタ ----

    private Outcome creation(CallExpression call, ObjectCreationExpr creation) {
        Solved solved = solve(() -> facade.solve(creation));
        if (solved.declaration() instanceof ResolvedConstructorDeclaration constructor) {
            return guarded(() -> classify(constructor));
        }
        if (solved.failure() instanceof StackOverflowError e) {
            return resolverError(e);
        }
        if (resolution.sourceTypes().isAmbiguous()) {
            return unresolved(UnresolvedReason.AMBIGUOUS);
        }
        TypeUnit type = fallback.createdType(creation, call.owner());
        MethodSignature implicit = type == null ? null : synthetic.constructor(type);
        int arguments = creation.getArguments().size();
        if (implicit != null
                && implicit.parameterTypes().size() == arguments
                && writtenConstructors(type, arguments).isEmpty()) {
            return Outcome.Calls.one(implicit);
        }
        return fallback(call, solved, fallback.creation(creation, call.owner()));
    }

    private List<MethodSignature> writtenConstructors(TypeUnit type, int parameterCount) {
        return hierarchy.constructorsOf(type).stream()
                .map(MethodUnit::signature)
                .filter(s -> s.parameterTypes().size() == parameterCount)
                .toList();
    }

    private Outcome classify(ResolvedConstructorDeclaration constructor) {
        MethodUnit written =
                constructor.toAst().map(structure.methodByNode()::get).orElse(null);
        if (written != null) {
            return Outcome.Calls.one(written.signature());
        }
        ResolvedReferenceTypeDeclaration declaring = constructor.declaringType();
        if (isLocalType(declaring)) {
            return IGNORED;
        }
        TypeUnit type = hierarchy.unitOf(declaring);
        if (type == null) {
            return EXTERNAL;
        }
        MethodSignature implicit = synthetic.constructor(type);
        if (implicit != null) {
            return Outcome.Calls.one(implicit);
        }
        // 部品は、コンパクトコンストラクタの代わりに、宣言の位置のない正準コンストラクタを返す
        return hierarchy.constructorsOf(type).stream()
                .filter(c -> c.kind() == MethodUnit.Kind.COMPACT_CONSTRUCTOR)
                .map(MethodUnit::signature)
                .filter(s -> s.parameterTypes().size() == constructor.getNumberOfParams())
                .findFirst()
                .<Outcome>map(Outcome.Calls::one)
                .orElseGet(() -> unresolved(
                        UnresolvedReason.NOT_IN_SOURCE, "unmapped source constructor " + type.declaredName()));
    }

    private Outcome delegation(CallExpression call, ExplicitConstructorInvocationStmt statement) {
        TypeDeclaration<?> enclosing = enclosingType(statement);
        if (statement.isThis() && enclosing != null && hierarchy.isLocal(enclosing)) {
            return IGNORED;
        }
        Solved solved = new Solved(null, null);
        // 部品は this(...) の呼び出し先を、record と enum を飛ばして、いちばん近いクラスから探してしまう
        if (enclosing instanceof ClassOrInterfaceDeclaration) {
            solved = solve(() -> facade.solve(statement));
            if (solved.declaration() instanceof ResolvedConstructorDeclaration constructor) {
                return guarded(() -> classify(constructor));
            }
            if (solved.failure() instanceof StackOverflowError e) {
                return resolverError(e);
            }
            if (resolution.sourceTypes().isAmbiguous()) {
                return unresolved(UnresolvedReason.AMBIGUOUS);
            }
        }
        if (enclosing != null && hierarchy.isLocal(enclosing)) {
            return unresolved(UnresolvedReason.NOT_IN_SOURCE);
        }
        return fallback(call, solved, fallback.delegation(statement, call.owner()));
    }

    private static TypeDeclaration<?> enclosingType(Node node) {
        for (Node n = node; n != null; n = n.getParentNode().orElse(null)) {
            if (n instanceof TypeDeclaration<?> type) {
                return type;
            }
        }
        return null;
    }

    private Outcome implicitSuper(CallExpression call) {
        TypeUnit superclass = hierarchy.superclassOf(call.owner());
        MethodSignature implicit = synthetic.constructor(superclass);
        if (implicit != null && implicit.parameterTypes().isEmpty()) {
            return Outcome.Calls.one(implicit);
        }
        List<MethodSignature> written = writtenConstructors(superclass, 0);
        return written.isEmpty() ? IGNORED : Outcome.Calls.one(written.getFirst());
    }

    private Outcome enumConstant(CallExpression call) {
        int arguments = ((EnumConstantDeclaration) call.node()).getArguments().size();
        MethodSignature implicit = synthetic.constructor(call.owner());
        if (implicit != null) {
            return arguments == 0 ? Outcome.Calls.one(implicit) : IGNORED;
        }
        List<MethodSignature> matching = writtenConstructors(call.owner(), arguments);
        return matching.size() == 1
                ? Outcome.Calls.one(matching.getFirst())
                : unresolved(UnresolvedReason.AMBIGUOUS);
    }

    // ---- X::new ----

    private Outcome constructorReference(CallExpression call, MethodReferenceExpr reference) {
        if (!(reference.getScope() instanceof TypeExpr written)) {
            return unresolved(UnresolvedReason.RECEIVER_UNKNOWN);
        }
        if (written.getType().isArrayType()) {
            return IGNORED;
        }
        ResolvedType type;
        try {
            type = facade.convertToUsage(written.getType());
        } catch (UnsolvedSymbolException e) {
            return unresolved(
                    resolution.sourceTypes().isAmbiguous()
                            ? UnresolvedReason.AMBIGUOUS
                            : UnresolvedReason.NOT_IN_SOURCE);
        } catch (RuntimeException | StackOverflowError e) {
            return resolverError(e);
        }
        ResolvedReferenceTypeDeclaration declaration = type.isReferenceType()
                ? type.asReferenceType().getTypeDeclaration().orElse(null)
                : null;
        if (declaration == null) {
            return unresolved(UnresolvedReason.RECEIVER_UNKNOWN);
        }
        return guarded(() -> {
            if (isLocalType(declaration)) {
                return IGNORED;
            }
            TypeUnit unit = hierarchy.unitOf(declaration);
            return unit == null ? EXTERNAL : chooseConstructor(unit, functionParameters(reference));
        });
    }

    private Outcome chooseConstructor(TypeUnit type, List<String> parameters) {
        List<MethodSignature> candidates = new ArrayList<>(
                hierarchy.constructorsOf(type).stream().map(MethodUnit::signature).toList());
        if (synthetic.constructor(type) != null) {
            candidates.add(synthetic.constructor(type));
        }
        if (parameters != null) {
            candidates.removeIf(c -> c.parameterTypes().size() != parameters.size());
            if (candidates.size() > 1) {
                List<MethodSignature> exact = candidates.stream()
                        .filter(c -> c.parameterTypes().equals(parameters))
                        .toList();
                candidates = !exact.isEmpty()
                        ? exact
                        : candidates.stream()
                                .filter(c -> unboxed(c.parameterTypes()).equals(unboxed(parameters)))
                                .toList();
            }
        }
        return candidates.size() == 1
                ? Outcome.Calls.one(candidates.getFirst())
                : unresolved(UnresolvedReason.AMBIGUOUS);
    }

    private static List<String> unboxed(List<String> types) {
        return types.stream().map(type -> UNBOXED.getOrDefault(type, type)).toList();
    }

    /** 参照を受け取る関数型のメソッドの引数の型。分からなければ null。 */
    private List<String> functionParameters(MethodReferenceExpr reference) {
        List<String> parameters = functionParameters(typeOf(reference));
        if (parameters != null) {
            return parameters;
        }
        try {
            return switch (reference.getParentNode().orElse(null)) {
                case VariableDeclarator variable when !variable.getType().isVarType() ->
                    functionParameters(facade.convertToUsage(variable.getType()));
                case CastExpr cast -> functionParameters(facade.convertToUsage(cast.getType()));
                case null, default -> null;
            };
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    private List<String> functionParameters(ResolvedType type) {
        if (type == null || !type.isReferenceType()) {
            return null;
        }
        try {
            // 部品が返すのは型引数を当てはめる前のメソッドなので、ここで当てはめる
            ResolvedTypeParametersMap actual = type.asReferenceType().typeParametersMap();
            return FunctionalInterfaceLogic.getFunctionalMethod(type)
                    .map(method -> method.getParamTypes().stream()
                            .map(actual::replaceAll)
                            .map(CallResolver::bound)
                            .map(CallResolver::erased)
                            .map(hierarchy::erasedName)
                            .toList())
                    .orElse(null);
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    /** {@code ? super X} と {@code ? extends X} は X とする。 */
    private static ResolvedType bound(ResolvedType type) {
        return type.isWildcard() && type.asWildcard().isBounded() ? type.asWildcard().getBoundedType() : type;
    }
}
