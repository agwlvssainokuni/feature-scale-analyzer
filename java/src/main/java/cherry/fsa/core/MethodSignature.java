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

package cherry.fsa.core;

import java.util.Arrays;
import java.util.List;

/**
 * メソッドを一意に表すシグネチャ {@code 型#名前(引数の型,...)}。等しさも並び順も、この文字列で決める。
 *
 * @param text 正規形の文字列
 * @param declaringType 宣言した型の FQCN。入れ子は {@code $} で区切る
 * @param name メソッドの名前。コンストラクタは {@code <init>}、static の初期化は {@code <clinit>}
 * @param parameterTypes 型引数を消した引数の型
 */
public record MethodSignature(String text, String declaringType, String name, List<String> parameterTypes)
        implements Comparable<MethodSignature> {

    public static final String CONSTRUCTOR = "<init>";
    public static final String STATIC_INITIALIZER = "<clinit>";

    public static MethodSignature of(String declaringType, String name, List<String> parameterTypes) {
        String text = declaringType + "#" + name + "(" + String.join(",", parameterTypes) + ")";
        if (declaringType.isEmpty() || name.isEmpty() || parameterTypes.contains("") || hasSpace(text)) {
            throw new InternalException("invalid method signature: " + text);
        }
        return new MethodSignature(text, declaringType, name, List.copyOf(parameterTypes));
    }

    /** 正規形の文字列を読む。形が違えば null。 */
    public static MethodSignature parse(String text) {
        // 重なりを区別した型の名前には相対パスが入る。名前と引数には # が入らないので、後ろから探す
        int hash = text.lastIndexOf('#');
        int open = text.indexOf('(', hash + 1);
        if (hash <= 0 || open <= hash + 1 || !text.endsWith(")") || hasSpace(text)) {
            return null;
        }
        String parameters = text.substring(open + 1, text.length() - 1);
        List<String> types = parameters.isEmpty() ? List.of() : Arrays.asList(parameters.split(",", -1));
        return types.contains("")
                ? null
                : new MethodSignature(
                        text, text.substring(0, hash), text.substring(hash + 1, open), List.copyOf(types));
    }

    private static boolean hasSpace(String text) {
        return text.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    public boolean isConstructor() {
        return name.equals(CONSTRUCTOR);
    }

    public boolean isStaticInitializer() {
        return name.equals(STATIC_INITIALIZER);
    }

    @Override
    public int compareTo(MethodSignature other) {
        return text.compareTo(other.text);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MethodSignature signature && text.equals(signature.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
