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

import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeNames;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 宣言に付いたアノテーションを、ソースの中の合成アノテーションをたどって調べる。 */
final class AnnotationIndex {

    /**
     * 見つかったアノテーション。
     *
     * @param written 宣言に書かれたアノテーションの FQCN
     * @param standard たどり着いた標準のアノテーションの FQCN
     * @param expression 標準のアノテーションが書かれている場所
     */
    record Match(String written, String standard, AnnotationExpr expression) {}

    private final TypeNames names;
    private final Map<String, NodeWithAnnotations<?>> annotationTypes = new HashMap<>();

    AnnotationIndex(Structure structure) {
        names = structure.typeNames();
        for (TypeUnit type : structure.types()) {
            if (type.kind() == TypeUnit.Kind.ANNOTATION && type.node() instanceof NodeWithAnnotations<?> node) {
                annotationTypes.putIfAbsent(type.declaredName(), node);
            }
        }
    }

    /** 書かれた順で最初に、標準のアノテーションのどれかに当てはまるもの。なければ null。 */
    Match find(Node declaration, Set<String> standards) {
        if (declaration instanceof NodeWithAnnotations<?> annotated) {
            for (AnnotationExpr annotation : annotated.getAnnotations()) {
                Match found = follow(annotation, standards);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private Match follow(AnnotationExpr start, Set<String> standards) {
        String written = nameOf(start);
        Set<String> visited = new HashSet<>();
        Deque<AnnotationExpr> waiting = new ArrayDeque<>(List.of(start));
        while (!waiting.isEmpty()) {
            AnnotationExpr annotation = waiting.removeFirst();
            String name = nameOf(annotation);
            if (standards.contains(name)) {
                return new Match(written, name, annotation);
            }
            NodeWithAnnotations<?> type = annotationTypes.get(name);
            if (type != null && visited.add(name)) {
                waiting.addAll(type.getAnnotations());
            }
        }
        return null;
    }

    private String nameOf(AnnotationExpr annotation) {
        return names.resolve(annotation.getNameAsString(), annotation);
    }
}
