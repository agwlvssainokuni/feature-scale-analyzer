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
import cherry.fsa.graph.CallExpression.Kind;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.Position;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationMemberDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import java.util.ArrayList;
import java.util.List;

/** 呼び出しの式を集め、呼び出し元のメソッドを決める。ラムダ式・無名クラス・ローカルの型の中の式は、囲むメソッドのものとする。 */
final class CallCollector {

    private final Structure structure;
    private final TypeHierarchy hierarchy;
    private final SyntheticMethods synthetic;
    private final List<CallExpression> found = new ArrayList<>();

    private CallCollector(Structure structure, TypeHierarchy hierarchy, SyntheticMethods synthetic) {
        this.structure = structure;
        this.hierarchy = hierarchy;
        this.synthetic = synthetic;
    }

    static List<CallExpression> collect(Structure structure, TypeHierarchy hierarchy, SyntheticMethods synthetic) {
        CallCollector collector = new CallCollector(structure, hierarchy, synthetic);
        structure.types().forEach(collector::type);
        return collector.found;
    }

    private void type(TypeUnit type) {
        if (type.node() instanceof EnumConstantDeclaration constant) {
            // 本体の初期化は、enum の定数を作るときに動く
            TypeUnit enumeration =
                    structure.typeByNode().get(constant.getParentNode().orElseThrow());
            List<MethodSignature> callers = staticCallers(enumeration);
            members(type, constant.getClassBody(), callers, callers);
            return;
        }
        TypeDeclaration<?> declaration = (TypeDeclaration<?>) type.node();
        List<MethodSignature> staticCallers = staticCallers(type);
        if (declaration instanceof EnumDeclaration enumeration) {
            for (EnumConstantDeclaration constant : enumeration.getEntries()) {
                add(Kind.ENUM_CONSTANT, constant, type, staticCallers);
                constant.getArguments().forEach(argument -> walk(argument, type, staticCallers));
            }
        }
        members(type, declaration.getMembers(), instanceCallers(type), staticCallers);
        if (type.kind() == TypeUnit.Kind.CLASS) {
            implicitSuper(type, declaration);
        }
    }

    private List<MethodSignature> staticCallers(TypeUnit type) {
        MethodSignature initializer = synthetic.staticInitializer(type);
        return initializer == null ? List.of() : List.of(initializer);
    }

    /** インスタンスの初期化を動かすコンストラクタ。{@code this(...)} に委ねるものは、委ねた先が動かす。 */
    private List<MethodSignature> instanceCallers(TypeUnit type) {
        List<MethodUnit> written = hierarchy.constructorsOf(type);
        if (written.isEmpty()) {
            MethodSignature implicit = synthetic.constructor(type);
            return implicit == null ? List.of() : List.of(implicit);
        }
        return written.stream()
                .filter(c -> {
                    ExplicitConstructorInvocationStmt delegation = delegationOf(c.node());
                    return delegation == null || !delegation.isThis();
                })
                .map(MethodUnit::signature)
                .toList();
    }

    /** コンストラクタの本体の {@code this(...)} か {@code super(...)}。なければ null。 */
    private static ExplicitConstructorInvocationStmt delegationOf(Node constructor) {
        // Java 25 からは、this(...)・super(...) の前にも文を書ける
        return constructor instanceof ConstructorDeclaration declaration
                ? declaration.getBody().getStatements().stream()
                        .filter(ExplicitConstructorInvocationStmt.class::isInstance)
                        .map(ExplicitConstructorInvocationStmt.class::cast)
                        .findFirst()
                        .orElse(null)
                : null;
    }

    private void implicitSuper(TypeUnit type, TypeDeclaration<?> declaration) {
        if (hierarchy.superclassOf(type) == null) {
            return;
        }
        List<MethodUnit> written = hierarchy.constructorsOf(type);
        for (MethodUnit constructor : written) {
            if (delegationOf(constructor.node()) == null) {
                add(Kind.IMPLICIT_SUPER, constructor.node(), type, List.of(constructor.signature()));
            }
        }
        if (written.isEmpty()) {
            add(Kind.IMPLICIT_SUPER, declaration, type, List.of(synthetic.constructor(type)));
        }
    }

    private void members(
            TypeUnit type,
            List<BodyDeclaration<?>> members,
            List<MethodSignature> instanceCallers,
            List<MethodSignature> staticCallers) {
        for (BodyDeclaration<?> member : members) {
            switch (member) {
                case MethodDeclaration m -> m.getBody().ifPresent(body -> walk(body, type, callerOf(m)));
                case ConstructorDeclaration c -> walk(c.getBody(), type, callerOf(c));
                case CompactConstructorDeclaration c -> walk(c.getBody(), type, callerOf(c));
                case AnnotationMemberDeclaration a ->
                    a.getDefaultValue().ifPresent(value -> walk(value, type, callerOf(a)));
                case FieldDeclaration f -> {
                    List<MethodSignature> callers =
                            f.isStatic() || type.isInterface() ? staticCallers : instanceCallers;
                    f.getVariables()
                            .forEach(v -> v.getInitializer().ifPresent(value -> walk(value, type, callers)));
                }
                case InitializerDeclaration block ->
                    walk(block.getBody(), type, block.isStatic() ? staticCallers : instanceCallers);
                default -> {
                    // 入れ子の型は、その型として集める
                }
            }
        }
    }

    private List<MethodSignature> callerOf(Node method) {
        return List.of(structure.methodByNode().get(method).signature());
    }

    private void walk(Node root, TypeUnit owner, List<MethodSignature> callers) {
        // walk は明示のスタックを使うので、長い式でもスタックがあふれない
        root.walk(Node.TreeTraversal.PREORDER, node -> {
            switch (node) {
                case MethodCallExpr _ -> add(Kind.METHOD_CALL, node, owner, callers);
                case ObjectCreationExpr _ -> add(Kind.CREATION, node, owner, callers);
                case ExplicitConstructorInvocationStmt _ -> add(Kind.DELEGATION, node, owner, callers);
                case MethodReferenceExpr _ -> add(Kind.METHOD_REFERENCE, node, owner, callers);
                case TryStmt statement ->
                    statement.getResources().forEach(r -> add(Kind.RESOURCE_CLOSE, r, owner, callers));
                default -> {
                    // 呼び出しではない
                }
            }
        });
    }

    private void add(Kind kind, Node node, TypeUnit owner, List<MethodSignature> callers) {
        if (callers.isEmpty()) {
            return;
        }
        // a.b().c() の b と c を区別できるよう、メソッドの呼び出しは名前の位置とする
        Node located = node instanceof MethodCallExpr call ? call.getName() : node;
        Position position = located.getBegin().orElseThrow();
        found.add(new CallExpression(kind, node, owner, position, callers));
    }
}
