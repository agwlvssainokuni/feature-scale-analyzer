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

import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.TypeNames;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.Position;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.LiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.RecordPatternExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.resolution.UnsolvedSymbolException;
import com.github.javaparser.resolution.types.ResolvedType;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 型の解決の部品で決まらなかった呼び出しを、書かれた型と引数の型から決める。
 *
 * <p>名前と引数の数だけで推測することはしない。候補が 1 つでも、ソースの外の親から受け継ぐ同じ名前のメソッドが本当の呼び出し先かもしれないため。
 */
final class NameBasedResolver {

    /**
     * 結果。callee か reason のどちらかがある。
     *
     * @param receiverKnown 受け手の型が分かったか
     */
    record Result(MethodUnit callee, UnresolvedReason reason, boolean receiverKnown) {

        static Result found(MethodUnit callee) {
            return new Result(callee, null, true);
        }

        static Result failed(UnresolvedReason reason) {
            return new Result(null, reason, true);
        }

        /** 受け手の型を決められない式。 */
        static final Result UNKNOWN_RECEIVER = new Result(null, UnresolvedReason.RECEIVER_UNKNOWN, false);
    }

    private static final Result NOT_IN_SOURCE = Result.failed(UnresolvedReason.NOT_IN_SOURCE);
    private static final Result AMBIGUOUS = Result.failed(UnresolvedReason.AMBIGUOUS);

    /** 分からない型と、どこにもない型の印。型の名前には現れない文字で始める。 */
    private static final String UNKNOWN = "?";

    private static final String MISSING = "?missing";
    private static final String NULL = "?null";

    private static final Map<String, String> BOXES = Map.of(
            "boolean", "java.lang.Boolean",
            "byte", "java.lang.Byte",
            "char", "java.lang.Character",
            "short", "java.lang.Short",
            "int", "java.lang.Integer",
            "long", "java.lang.Long",
            "float", "java.lang.Float",
            "double", "java.lang.Double");

    private final TypeNames names;
    private final TypeHierarchy hierarchy;
    private final TypeResolution resolution;
    private final Map<Node, Map<String, List<Node>>> variables = new IdentityHashMap<>();

    NameBasedResolver(TypeNames names, TypeHierarchy hierarchy, TypeResolution resolution) {
        this.names = names;
        this.hierarchy = hierarchy;
        this.resolution = resolution;
    }

    Result call(MethodCallExpr call, TypeUnit owner) {
        Expression scope = call.getScope().orElse(null);
        TypeUnit receiver;
        if (scope == null || (scope instanceof ThisExpr self && self.getTypeName().isEmpty())) {
            receiver = owner;
        } else {
            String type = receiverType(scope, owner);
            if (type.equals(UNKNOWN)) {
                return Result.UNKNOWN_RECEIVER;
            }
            receiver = hierarchy.find(type, owner.relativePath());
        }
        if (receiver == null) {
            return NOT_IN_SOURCE;
        }
        List<MethodUnit> candidates = hierarchy.methodsOf(receiver).stream()
                .filter(m -> m.signature().name().equals(call.getNameAsString()))
                .toList();
        return choose(candidates, call.getArguments(), owner);
    }

    Result creation(ObjectCreationExpr creation, TypeUnit owner) {
        return constructor(createdType(creation, owner), creation.getArguments(), owner);
    }

    /** {@code new} する型がソースの型なら、その型。違えば null。 */
    TypeUnit createdType(ObjectCreationExpr creation, TypeUnit owner) {
        return hierarchy.find(names.erasure(creation.getType(), creation), owner.relativePath());
    }

    Result delegation(ExplicitConstructorInvocationStmt statement, TypeUnit owner) {
        TypeUnit target = statement.isThis() ? owner : hierarchy.superclassOf(owner);
        return constructor(target, statement.getArguments(), owner);
    }

    private Result constructor(TypeUnit type, List<Expression> arguments, TypeUnit owner) {
        return type == null ? NOT_IN_SOURCE : choose(hierarchy.constructorsOf(type), arguments, owner);
    }

    private Result choose(List<MethodUnit> methods, List<Expression> arguments, TypeUnit owner) {
        List<MethodUnit> candidates = methods.stream()
                .filter(m -> m.signature().parameterTypes().size() == arguments.size())
                .toList();
        if (candidates.isEmpty()) {
            return NOT_IN_SOURCE;
        }
        List<String> types = arguments.stream().map(a -> typeOf(a, owner)).toList();
        List<MethodUnit> matching = candidates.stream()
                .filter(m -> m.signature().parameterTypes().equals(types))
                .toList();
        if (matching.isEmpty() && !types.contains(MISSING) && !types.contains(UNKNOWN)) {
            matching = candidates.stream()
                    .filter(m -> accepts(m.signature().parameterTypes(), types, owner))
                    .toList();
        }
        if (matching.size() == 1) {
            return Result.found(matching.getFirst());
        }
        // 引数の型がどこにもなければ、依存 JAR を指定すると決まる見込みがある
        return types.stream().anyMatch(type -> isMissing(type, owner)) ? NOT_IN_SOURCE : AMBIGUOUS;
    }

    private boolean accepts(List<String> parameters, List<String> arguments, TypeUnit owner) {
        for (int i = 0; i < parameters.size(); i++) {
            if (!accepts(parameters.get(i), arguments.get(i), owner)) {
                return false;
            }
        }
        return true;
    }

    private boolean accepts(String parameter, String argument, TypeUnit owner) {
        if (parameter.equals(argument)) {
            return true;
        }
        boolean primitiveParameter = BOXES.containsKey(parameter);
        if (argument.equals(NULL)) {
            return !primitiveParameter;
        }
        if (primitiveParameter) {
            return BOXES.get(parameter).equals(argument);
        }
        if (BOXES.containsKey(argument)) {
            String box = BOXES.get(argument);
            return parameter.equals(box) || parameter.equals(TypeHierarchy.OBJECT);
        }
        return hierarchy.isSubtype(argument, parameter, owner.relativePath());
    }

    // ---- 書かれた型 ----

    /** 受け手の型。分からなければ {@link #UNKNOWN}。 */
    private String receiverType(Expression scope, TypeUnit owner) {
        return switch (scope) {
            case EnclosedExpr enclosed -> receiverType(enclosed.getInner(), owner);
            case NameExpr name -> {
                String variable = variableType(name.getNameAsString(), name, owner);
                if (variable != null) {
                    yield variable;
                }
                String type = names.resolve(name.getNameAsString(), name);
                boolean isType = !type.equals(name.getNameAsString())
                        || Character.isUpperCase(name.getNameAsString().codePointAt(0));
                yield isType ? type : UNKNOWN;
            }
            case FieldAccessExpr access when access.getScope() instanceof ThisExpr self
                    && self.getTypeName().isEmpty() ->
                Objects.requireNonNullElse(fieldType(owner.node(), access.getNameAsString()), UNKNOWN);
            default -> UNKNOWN;
        };
    }

    private String typeOf(Expression argument, TypeUnit owner) {
        String type =
                switch (argument) {
                    case EnclosedExpr enclosed -> typeOf(enclosed.getInner(), owner);
                    case LiteralExpr literal -> literalType(literal);
                    case ObjectCreationExpr creation -> names.erasure(creation.getType(), creation);
                    case CastExpr cast -> names.erasure(cast.getType(), cast);
                    case NameExpr name -> variableType(name.getNameAsString(), name, owner);
                    case FieldAccessExpr access when access.getScope().isThisExpr() ->
                        fieldType(owner.node(), access.getNameAsString());
                    default -> null;
                };
        return type == null || type.equals(UNKNOWN) ? resolvedType(argument) : type;
    }

    private static String literalType(LiteralExpr literal) {
        return switch (literal) {
            case com.github.javaparser.ast.expr.NullLiteralExpr _ -> NULL;
            case com.github.javaparser.ast.expr.BooleanLiteralExpr _ -> "boolean";
            case com.github.javaparser.ast.expr.CharLiteralExpr _ -> "char";
            case com.github.javaparser.ast.expr.IntegerLiteralExpr _ -> "int";
            case com.github.javaparser.ast.expr.LongLiteralExpr _ -> "long";
            case com.github.javaparser.ast.expr.DoubleLiteralExpr number ->
                number.getValue().toLowerCase(java.util.Locale.ROOT).endsWith("f") ? "float" : "double";
            default -> "java.lang.String";
        };
    }

    private String resolvedType(Expression argument) {
        try {
            ResolvedType type = resolution.facade().getType(argument);
            return type.isNull() ? NULL : type.isTypeVariable() ? UNKNOWN : hierarchy.erasedName(type);
        } catch (UnsolvedSymbolException e) {
            return MISSING;
        } catch (RuntimeException | StackOverflowError e) {
            return UNKNOWN;
        }
    }

    /** 引数のどれかの型が、ソースにも JDK にも依存 JAR にもないか。 */
    boolean hasMissingArgument(MethodCallExpr call, TypeUnit owner) {
        return call.getArguments().stream()
                .anyMatch(argument ->
                        resolvedType(argument).equals(MISSING) || isMissing(typeOf(argument, owner), owner));
    }

    private boolean isMissing(String type, TypeUnit owner) {
        if (type.startsWith(UNKNOWN)) {
            return type.equals(MISSING);
        }
        String element = type.replace("[]", "");
        return !BOXES.containsKey(element)
                && !names.isSourceType(element)
                && resolution.find(element).isEmpty();
    }

    // ---- 変数 ----

    /** その場所から見える変数・フィールドの型。変数があっても型が分からなければ {@link #UNKNOWN}、変数がなければ null。 */
    private String variableType(String name, Node use, TypeUnit owner) {
        Node root = use;
        for (Node n = use; n != null && !hierarchy.isRecorded(n); n = n.getParentNode().orElse(null)) {
            root = n;
        }
        Node best = null;
        int bestDepth = -1;
        Position usedAt = use.getBegin().orElseThrow();
        for (Node candidate : variables
                .computeIfAbsent(root, NameBasedResolver::variablesIn)
                .getOrDefault(name, List.of())) {
            Node scope = scopeOf(candidate);
            boolean isField = scope != null && isField(candidate);
            if (scope != null
                    && (isField || candidate.getBegin().orElseThrow().isBefore(usedAt))
                    && (scope == use || scope.isAncestorOf(use))
                    && depth(scope) >= bestDepth) {
                best = candidate;
                bestDepth = depth(scope);
            }
        }
        return best == null ? fieldType(owner.node(), name) : declaredType(best, owner.relativePath());
    }

    private static Map<String, List<Node>> variablesIn(Node root) {
        Map<String, List<Node>> result = new java.util.HashMap<>();
        root.walk(Node.TreeTraversal.PREORDER, node -> {
            String name =
                    switch (node) {
                        case VariableDeclarator v -> v.getNameAsString();
                        case Parameter p -> p.getNameAsString();
                        case TypePatternExpr p -> p.getNameAsString();
                        default -> null;
                    };
            // 計測の対象のフィールドは、型から引く
            if (name != null && !(node.getParentNode().orElse(null) == root && root instanceof FieldDeclaration)) {
                result.computeIfAbsent(name, k -> new ArrayList<>()).add(node);
            }
        });
        return result;
    }

    private static boolean isField(Node variable) {
        return variable.getParentNode().orElse(null) instanceof FieldDeclaration;
    }

    /** 変数を使える範囲の節。 */
    private static Node scopeOf(Node variable) {
        Node parent = variable.getParentNode().orElse(null);
        if (variable instanceof Parameter || parent instanceof FieldDeclaration) {
            return variable instanceof Parameter
                    ? parent
                    : parent.getParentNode().orElse(null);
        }
        if (parent instanceof VariableDeclarationExpr declaration) {
            Node statement = declaration.getParentNode().orElse(null);
            return statement instanceof ExpressionStmt
                    ? statement.getParentNode().orElse(null)
                    : statement;
        }
        // パターンの変数は、囲む文の後ろでも使えることがあるので、囲むブロックの全体で使えるとみなす
        Node scope = parent;
        while (scope != null
                && !(scope instanceof BlockStmt
                        || scope instanceof SwitchEntry
                        || scope instanceof LambdaExpr
                        || scope instanceof CallableDeclaration<?>)) {
            scope = scope.getParentNode().orElse(null);
        }
        return scope;
    }

    private static int depth(Node node) {
        int depth = 0;
        for (Node n = node; n != null; n = n.getParentNode().orElse(null)) {
            depth++;
        }
        return depth;
    }

    private String declaredType(Node variable, String fromPath) {
        return switch (variable) {
            case Parameter p -> p.getType().isUnknownType()
                            || p.getType().isVarType()
                            || p.getType().isUnionType()
                    ? UNKNOWN
                    : names.erasure(p.getType(), p) + (p.isVarArgs() ? "[]" : "");
            case TypePatternExpr p -> p.getType().isVarType() ? componentType(p, fromPath) : names.erasure(p.getType(), p);
            case VariableDeclarator v when v.getType().isVarType() ->
                switch (v.getInitializer().orElse(null)) {
                    case ObjectCreationExpr creation -> names.erasure(creation.getType(), creation);
                    case CastExpr cast -> names.erasure(cast.getType(), cast);
                    case null, default -> UNKNOWN;
                };
            case VariableDeclarator v -> names.erasure(v.getType(), v);
            default -> UNKNOWN;
        };
    }

    /** {@code case Point(var x)} のように、record のパターンの中で {@code var} と書いた変数の型。 */
    private String componentType(TypePatternExpr variable, String fromPath) {
        if (variable.getParentNode().orElse(null) instanceof RecordPatternExpr pattern) {
            TypeUnit type = hierarchy.find(names.erasure(pattern.getType(), pattern), fromPath);
            int index = pattern.getPatternList().indexOf(variable);
            if (type != null
                    && type.node() instanceof RecordDeclaration definition
                    && index < definition.getParameters().size()) {
                Parameter component = definition.getParameter(index);
                return names.erasure(component.getType(), definition) + (component.isVarArgs() ? "[]" : "");
            }
        }
        return UNKNOWN;
    }

    /** 型のフィールドか record の成分の型。なければ null。 */
    private String fieldType(Node type, String name) {
        List<? extends Node> members =
                switch (type) {
                    case EnumConstantDeclaration constant -> constant.getClassBody();
                    case TypeDeclaration<?> declaration -> declaration.getMembers();
                    default -> List.of();
                };
        for (Node member : members) {
            if (member instanceof FieldDeclaration field) {
                for (VariableDeclarator variable : field.getVariables()) {
                    if (variable.getNameAsString().equals(name)) {
                        return names.erasure(variable.getType(), variable);
                    }
                }
            }
        }
        if (type instanceof RecordDeclaration definition) {
            for (Parameter component : definition.getParameters()) {
                if (component.getNameAsString().equals(name)) {
                    return names.erasure(component.getType(), definition) + (component.isVarArgs() ? "[]" : "");
                }
            }
        }
        return null;
    }
}
