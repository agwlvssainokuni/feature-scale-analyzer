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
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.MethodRecord;
import com.github.javaparser.ast.body.BodyDeclaration;
import java.util.List;

/**
 * 行の持ち主になるメソッド（コンストラクタとアノテーション型の要素を含む）。シグネチャで一意になる。
 *
 * @param inMethod このメソッドに帰属した行
 * @param annotations アノテーションの FQCN（書かれた順）
 * @param distinguished 同じシグネチャが重なったため、宣言した型の名前に場所を付けて区別したか
 * @param node 構文木の宣言
 */
public record MethodUnit(
        MethodSignature signature,
        String relativePath,
        int startLine,
        int endLine,
        LineCounts inMethod,
        List<String> annotations,
        ImplicitRole implicitRole,
        Kind kind,
        boolean hasBody,
        boolean isStatic,
        boolean distinguished,
        BodyDeclaration<?> node) {

    public enum Kind {
        METHOD,
        CONSTRUCTOR,
        COMPACT_CONSTRUCTOR,
        ANNOTATION_ELEMENT
    }

    public MethodRecord toRecord() {
        return new MethodRecord(signature, relativePath, startLine, endLine, implicitRole, inMethod, annotations);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MethodUnit unit && signature.equals(unit.signature);
    }

    @Override
    public int hashCode() {
        return signature.hashCode();
    }

    @Override
    public String toString() {
        return signature.toString();
    }
}
