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
import java.util.Set;

/**
 * 定義ファイルに書くメソッドの指定。
 *
 * @param declaringType 宣言した型の FQCN
 * @param name メソッドの名前
 * @param parameterTypes 引数の型。引数を括弧ごと省いた指定（すべてのオーバーロード）なら null
 */
public record MethodSelector(String declaringType, String name, List<String> parameterTypes) {

    private static final Set<String> PRIMITIVES =
            Set.of("boolean", "byte", "char", "short", "int", "long", "float", "double");
    private static final String FORM_FIX = "「型の FQCN#メソッド名(引数の型,...)」か「型の FQCN#メソッド名」の形で書いてください"
            + "（例：cherry.app.order.OrderController#place(java.lang.String,int)）。";

    /** 形の誤り。 */
    public static final class FormatException extends Exception {
        private final String fix;

        private FormatException(String reason, String fix) {
            super(reason);
            this.fix = fix;
        }

        public String fix() {
            return fix;
        }
    }

    public static MethodSelector parse(String text) throws FormatException {
        String shown = "メソッドの指定「" + DisplayText.quote(text) + "」";
        if (text.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))) {
            throw new FormatException(shown + "に空白があります。", "空白を入れずに書いてください。");
        }
        if (text.contains("...")) {
            throw new FormatException(
                    shown + "に可変長の引数（...）があります。",
                    "可変長の引数は配列の [] で書いてください（例：java.lang.String... は java.lang.String[]）。");
        }
        String withoutConstructor = text.replace("#" + MethodSignature.CONSTRUCTOR, "#");
        if (withoutConstructor.indexOf('<') >= 0 || withoutConstructor.indexOf('>') >= 0) {
            throw new FormatException(
                    shown + "に型引数（<...>）があります。",
                    "型引数を消して書いてください（例：java.util.List<java.lang.String> は java.util.List）。");
        }
        int hash = text.indexOf('#');
        if (hash <= 0 || hash != text.lastIndexOf('#') || hash == text.length() - 1) {
            throw new FormatException(shown + "の形が正しくありません。", FORM_FIX);
        }
        String type = text.substring(0, hash);
        String rest = text.substring(hash + 1);
        int open = rest.indexOf('(');
        String name = open < 0 ? rest : rest.substring(0, open);
        if (!isTypeName(type) || !(name.equals(MethodSignature.CONSTRUCTOR) || isIdentifier(name))) {
            throw new FormatException(shown + "の形が正しくありません。", FORM_FIX);
        }
        if (type.indexOf('.') < 0) {
            throw new FormatException(
                    shown + "の型にパッケージがありません。", "型はパッケージを含めた FQCN で書いてください（無名のパッケージの型は指定できません）。");
        }
        if (open < 0) {
            return new MethodSelector(type, name, null);
        }
        if (!rest.endsWith(")") || rest.indexOf('(', open + 1) >= 0 || rest.indexOf(')') != rest.length() - 1) {
            throw new FormatException(shown + "の括弧が正しくありません。", FORM_FIX);
        }
        String parameters = rest.substring(open + 1, rest.length() - 1);
        List<String> types = parameters.isEmpty() ? List.of() : Arrays.asList(parameters.split(",", -1));
        for (String parameter : types) {
            checkParameter(shown, parameter);
        }
        return new MethodSelector(type, name, List.copyOf(types));
    }

    private static void checkParameter(String shown, String parameter) throws FormatException {
        String element = parameter;
        while (element.endsWith("[]")) {
            element = element.substring(0, element.length() - 2);
        }
        if (!isTypeName(element)) {
            throw new FormatException(shown + "の引数の型の形が正しくありません。", FORM_FIX);
        }
        if (element.indexOf('.') < 0 && !PRIMITIVES.contains(element)) {
            throw new FormatException(
                    shown + "の引数の型「" + DisplayText.quote(element) + "」が FQCN ではありません。",
                    "引数の型は FQCN で書いてください（例：String は java.lang.String）。基本型（int など）はそのまま書けます。");
        }
    }

    /** {@code .} で区切った Java の識別子の並びか。 */
    public static boolean isTypeName(String text) {
        return Arrays.stream(text.split("\\.", -1)).allMatch(MethodSelector::isIdentifier);
    }

    private static boolean isIdentifier(String text) {
        return !text.isEmpty()
                && Character.isJavaIdentifierStart(text.codePointAt(0))
                && text.codePoints().allMatch(Character::isJavaIdentifierPart);
    }

    public boolean matches(MethodSignature signature) {
        return declaringType.equals(signature.declaringType())
                && name.equals(signature.name())
                && (parameterTypes == null || parameterTypes.equals(signature.parameterTypes()));
    }

    /** 正規形の文字列。 */
    @Override
    public String toString() {
        String base = declaringType + "#" + name;
        return parameterTypes == null ? base : base + "(" + String.join(",", parameterTypes) + ")";
    }
}
