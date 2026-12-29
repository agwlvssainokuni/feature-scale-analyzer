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

import cherry.fsa.data.TypeRecord;
import com.github.javaparser.ast.Node;
import java.util.List;

/**
 * ソースの型。FQCN で一意になる。ローカルクラスと無名クラスは含まない。
 *
 * @param fqcn 入れ子を {@code $} で区切った名前。重なった型は {@code FQCN@パス:行}
 * @param declaredName 重なりを区別する前の FQCN
 * @param supertypes 親の型の FQCN（型引数は消す）。クラスは extends、implements の順
 * @param enclosingType 外側の型の FQCN。最上位の型なら null
 * @param node 構文木の宣言。enum 定数の本体なら、その定数の宣言
 */
public record TypeUnit(
        String fqcn,
        String declaredName,
        String relativePath,
        Kind kind,
        List<String> annotations,
        List<String> supertypes,
        boolean isSpringComponent,
        String enclosingType,
        Node node) {

    public enum Kind {
        CLASS,
        INTERFACE,
        ENUM,
        RECORD,
        ANNOTATION,
        ENUM_CONSTANT_BODY
    }

    public boolean isInterface() {
        return kind == Kind.INTERFACE || kind == Kind.ANNOTATION;
    }

    public TypeRecord toRecord() {
        return new TypeRecord(fqcn, relativePath, annotations, supertypes, isInterface(), isSpringComponent);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TypeUnit unit && fqcn.equals(unit.fqcn);
    }

    @Override
    public int hashCode() {
        return fqcn.hashCode();
    }

    @Override
    public String toString() {
        return fqcn;
    }
}
