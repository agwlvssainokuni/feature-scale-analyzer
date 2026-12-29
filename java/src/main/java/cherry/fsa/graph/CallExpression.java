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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.JavaToken;
import com.github.javaparser.Position;
import com.github.javaparser.ast.Node;
import java.util.List;

/**
 * ソースの中の呼び出しの式。
 *
 * @param node 式。書かれていない {@code super()} なら、コンストラクタか型の宣言
 * @param owner 式を持つ、名前のある型
 * @param callers 呼び出し元。初期化の式では複数になりうる
 */
record CallExpression(
        Kind kind, Node node, TypeUnit owner, Position position, List<MethodSignature> callers) {

    enum Kind {
        METHOD_CALL,
        CREATION,
        /** {@code this(...)} と {@code super(...)}。 */
        DELEGATION,
        METHOD_REFERENCE,
        ENUM_CONSTANT,
        /** try-with-resources の資源の、暗黙の {@code close()}。 */
        RESOURCE_CLOSE,
        IMPLICIT_SUPER
    }

    private static final int MAX_TEXT = 1_000;

    String relativePath() {
        return owner.relativePath();
    }

    /** 式の文。空白とコメントは 1 つの空白にまとめ、表示用に加工する。 */
    String text() {
        if (node.getTokenRange().isEmpty()) {
            return node.getClass().getSimpleName();
        }
        // 深い式でも再帰しないよう、構文木ではなく字句から作る
        StringBuilder text = new StringBuilder();
        for (JavaToken token : node.getTokenRange().get()) {
            if (!token.getCategory().isWhitespaceOrComment()) {
                text.append(token.getText());
            } else if (!text.isEmpty() && text.charAt(text.length() - 1) != ' ') {
                text.append(' ');
            }
            if (text.length() > MAX_TEXT) {
                break;
            }
        }
        return DisplayText.quote(text.toString().strip());
    }
}
