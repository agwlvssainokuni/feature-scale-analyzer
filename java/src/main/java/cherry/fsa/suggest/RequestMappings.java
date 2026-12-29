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

package cherry.fsa.suggest;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** リクエストマッピングのアノテーションから、{@code GET /orders/{id}} の形の説明を作る。 */
final class RequestMappings {

    private static final String PACKAGE = "org.springframework.web.bind.annotation.";
    private static final String REQUEST_MAPPING = PACKAGE + "RequestMapping";
    private static final Map<String, String> SHORTCUTS = Map.of(
            PACKAGE + "GetMapping", "GET",
            PACKAGE + "PostMapping", "POST",
            PACKAGE + "PutMapping", "PUT",
            PACKAGE + "DeleteMapping", "DELETE",
            PACKAGE + "PatchMapping", "PATCH");
    private static final Set<String> HTTP_METHODS =
            Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE");

    static final Set<String> ANNOTATIONS = Set.of(
            REQUEST_MAPPING,
            PACKAGE + "GetMapping",
            PACKAGE + "PostMapping",
            PACKAGE + "PutMapping",
            PACKAGE + "DeleteMapping",
            PACKAGE + "PatchMapping");

    private final AnnotationIndex annotations;

    RequestMappings(AnnotationIndex annotations) {
        this.annotations = annotations;
    }

    String describe(AnnotationIndex.Match mapping, Node type) {
        AnnotationIndex.Match outer = annotations.find(type, ANNOTATIONS);
        String prefix = outer == null ? "" : path(outer.expression());
        String path = path(mapping.expression());
        if (prefix == null || path == null) {
            return "@" + CandidateFinder.simpleName(mapping.written());
        }
        return httpMethod(mapping) + " " + join(prefix, path);
    }

    private static String httpMethod(AnnotationIndex.Match mapping) {
        String shortcut = SHORTCUTS.get(mapping.standard());
        if (shortcut != null) {
            return shortcut;
        }
        String name =
                switch (first(attribute(mapping.expression(), "method"))) {
                    case FieldAccessExpr field -> field.getNameAsString();
                    case NameExpr imported -> imported.getNameAsString();
                    case null, default -> "";
                };
        return HTTP_METHODS.contains(name) ? name : "@RequestMapping";
    }

    /** 最初のパス。書かれていなければ空、文字列のリテラルとして読めなければ null。 */
    private static String path(AnnotationExpr annotation) {
        Expression written = attribute(annotation, "value");
        if (written == null) {
            written = attribute(annotation, "path");
        }
        return switch (first(written)) {
            case null -> "";
            case StringLiteralExpr literal -> literal.asString();
            default -> null;
        };
    }

    private static Expression attribute(AnnotationExpr annotation, String name) {
        return switch (annotation) {
            case SingleMemberAnnotationExpr single when name.equals("value") -> single.getMemberValue();
            case NormalAnnotationExpr normal ->
                normal.getPairs().stream()
                        .filter(pair -> pair.getNameAsString().equals(name))
                        .map(MemberValuePair::getValue)
                        .findFirst()
                        .orElse(null);
            default -> null;
        };
    }

    /** 並びなら最初の値。空の並びと、値がないときは null。 */
    private static Expression first(Expression value) {
        if (value instanceof ArrayInitializerExpr array) {
            List<Expression> values = array.getValues();
            return values.isEmpty() ? null : values.getFirst();
        }
        return value;
    }

    /** {@code /} が重ならず欠けないようにつなぐ。 */
    private static String join(String prefix, String path) {
        String head = prefix.isEmpty() || prefix.startsWith("/") ? prefix : "/" + prefix;
        if (path.isEmpty()) {
            return head.isEmpty() ? "/" : head;
        }
        String base = head.endsWith("/") ? head.substring(0, head.length() - 1) : head;
        return base + (path.startsWith("/") ? path : "/" + path);
    }
}
