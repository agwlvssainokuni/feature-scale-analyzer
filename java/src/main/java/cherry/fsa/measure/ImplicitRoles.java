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

import cherry.fsa.core.ImplicitRole;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithMembers;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** フレームワークから暗黙に呼ばれるメソッドを見分ける。 */
final class ImplicitRoles {

    private static final String AUTOWIRED = "org.springframework.beans.factory.annotation.Autowired";
    private static final Set<String> SPRING_STEREOTYPES = Set.of(
            "org.springframework.stereotype.Component",
            "org.springframework.stereotype.Service",
            "org.springframework.stereotype.Repository",
            "org.springframework.stereotype.Controller",
            "org.springframework.web.bind.annotation.RestController",
            "org.springframework.web.bind.annotation.ControllerAdvice",
            "org.springframework.web.bind.annotation.RestControllerAdvice",
            "org.springframework.context.annotation.Configuration",
            "org.springframework.boot.autoconfigure.SpringBootApplication");

    private final Set<String> stereotypes = new HashSet<>(SPRING_STEREOTYPES);

    /** @param sourceAnnotations ソースのアノテーション型と、それに付いたアノテーション。合成アノテーションも印とみなす */
    ImplicitRoles(Map<String, List<String>> sourceAnnotations) {
        boolean added = true;
        while (added) {
            added = false;
            for (Map.Entry<String, List<String>> entry : sourceAnnotations.entrySet()) {
                if (isSpringComponent(entry.getValue())) {
                    added |= stereotypes.add(entry.getKey());
                }
            }
        }
    }

    boolean isSpringComponent(List<String> annotations) {
        return annotations.stream().anyMatch(stereotypes::contains);
    }

    /** 起点かどうかを除いた役割。 */
    ImplicitRole roleOf(
            BodyDeclaration<?> node, MethodUnit.Kind kind, List<String> annotations, int parameters, boolean spring) {
        return switch (kind) {
            case CONSTRUCTOR, COMPACT_CONSTRUCTOR ->
                (spring && parameters > 0) || annotations.contains(AUTOWIRED)
                        ? ImplicitRole.INJECT_CONSTRUCTOR
                        : ImplicitRole.NORMAL;
            case METHOD ->
                isGetter((MethodDeclaration) node) || isSetter((MethodDeclaration) node)
                        ? ImplicitRole.GETTER_SETTER
                        : ImplicitRole.NORMAL;
            case ANNOTATION_ELEMENT -> ImplicitRole.NORMAL;
        };
    }

    /** 名前だけでなく、フィールドを返すだけの本体であることまで見る。処理を含むメソッドを取り違えないため。 */
    private static boolean isGetter(MethodDeclaration method) {
        String type = method.getType().asString();
        boolean named = hasPrefix(method, "get")
                || (hasPrefix(method, "is") && Set.of("boolean", "Boolean", "java.lang.Boolean").contains(type));
        return named
                && !method.isStatic()
                && method.getParameters().isEmpty()
                && !method.getType().isVoidType()
                && onlyStatement(method) instanceof ReturnStmt statement
                && isField(statement.getExpression().orElse(null), method, null);
    }

    private static boolean isSetter(MethodDeclaration method) {
        if (!hasPrefix(method, "set")
                || method.isStatic()
                || method.getParameters().size() != 1
                || !method.getType().isVoidType()) {
            return false;
        }
        String parameter = method.getParameter(0).getNameAsString();
        return onlyStatement(method) instanceof ExpressionStmt statement
                && statement.getExpression() instanceof AssignExpr assign
                && assign.getOperator() == AssignExpr.Operator.ASSIGN
                && assign.getValue() instanceof NameExpr value
                && value.getNameAsString().equals(parameter)
                && isField(assign.getTarget(), method, parameter);
    }

    private static boolean hasPrefix(MethodDeclaration method, String prefix) {
        String name = method.getNameAsString();
        return name.startsWith(prefix)
                && name.length() > prefix.length()
                && Character.isUpperCase(name.codePointAt(prefix.length()));
    }

    private static Statement onlyStatement(MethodDeclaration method) {
        return method.getBody()
                .filter(body -> body.getStatements().size() == 1)
                .map(body -> body.getStatement(0))
                .orElse(null);
    }

    /** 宣言した型のフィールドか record の成分を指す {@code x} か {@code this.x}。 */
    private static boolean isField(Expression expression, MethodDeclaration method, String shadowedBy) {
        String name =
                switch (expression) {
                    case NameExpr simple when !simple.getNameAsString().equals(shadowedBy) -> simple.getNameAsString();
                    case FieldAccessExpr access
                    when access.getScope().isThisExpr()
                            && access.getScope().asThisExpr().getTypeName().isEmpty() -> access.getNameAsString();
                    case null, default -> null;
                };
        Optional<Node> owner = method.getParentNode();
        if (name == null || owner.isEmpty()) {
            return false;
        }
        boolean component = owner.get() instanceof RecordDeclaration declaration
                && declaration.getParameters().stream()
                        .anyMatch(p -> p.getNameAsString().equals(name));
        return component
                || membersOf(owner.get()).stream()
                        .filter(FieldDeclaration.class::isInstance)
                        .flatMap(f -> ((FieldDeclaration) f).getVariables().stream())
                        .anyMatch(v -> v.getNameAsString().equals(name));
    }

    private static List<BodyDeclaration<?>> membersOf(Node owner) {
        return switch (owner) {
            case TypeDeclaration<?> type -> type.getMembers();
            case NodeWithMembers<?> members -> members.getMembers();
            case com.github.javaparser.ast.body.EnumConstantDeclaration constant -> constant.getClassBody();
            default -> List.of();
        };
    }
}
