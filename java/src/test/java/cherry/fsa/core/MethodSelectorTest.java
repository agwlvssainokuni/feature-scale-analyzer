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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MethodSelectorTest {

    @Test
    void 引数を省くとすべてのオーバーロードに当たる() throws Exception {
        MethodSelector all = MethodSelector.parse("a.B#run");
        MethodSelector none = MethodSelector.parse("a.B#run()");
        MethodSignature noArgs = MethodSignature.of("a.B", "run", List.of());
        MethodSignature oneArg = MethodSignature.of("a.B", "run", List.of("int"));
        assertThat(all.matches(noArgs)).isTrue();
        assertThat(all.matches(oneArg)).isTrue();
        assertThat(none.matches(noArgs)).isTrue();
        assertThat(none.matches(oneArg)).isFalse();
        assertThat(all.matches(MethodSignature.of("a.C", "run", List.of()))).isFalse();
    }

    @Test
    void コンストラクタと入れ子の型と配列を指定できる() throws Exception {
        MethodSelector selector = MethodSelector.parse("a.Outer$Inner#<init>(java.lang.String[],int)");
        assertThat(selector).hasToString("a.Outer$Inner#<init>(java.lang.String[],int)");
        assertThat(selector.parameterTypes()).containsExactly("java.lang.String[]", "int");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "a.B#run(java.util.List<String>) | 型引数を消して",
        "a.B#run(java.lang.String...) | 可変長の引数は配列の",
        "B#run | パッケージを含めた FQCN",
        "a.B#run(String) | 引数の型は FQCN で",
        "a.B#run(int, int) | 空白を入れずに",
        "a.B.run | の形で書いてください",
        "a.B#run(int | の形で書いてください",
        "a.B#x#run | の形で書いてください",
        "a.B# | の形で書いてください",
    })
    void 書き間違いに直し方を示す(String text, String fix) {
        assertThatThrownBy(() -> MethodSelector.parse(text))
                .isInstanceOfSatisfying(
                        MethodSelector.FormatException.class, e -> assertThat(e.fix()).contains(fix));
    }

    @Test
    void シグネチャの文字列を読み戻せる() {
        MethodSignature signature = MethodSignature.parse("a.B@src/x#y/B.java:3#run(int,a.C$D[])");
        assertThat(signature.declaringType()).isEqualTo("a.B@src/x#y/B.java:3");
        assertThat(signature.name()).isEqualTo("run");
        assertThat(signature.parameterTypes()).containsExactly("int", "a.C$D[]");
        assertThat(MethodSignature.parse("a.B")).isNull();
        assertThat(MethodSignature.parse("a.B#run(int,)")).isNull();
    }
}
