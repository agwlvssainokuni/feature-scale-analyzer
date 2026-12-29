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

import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.core.LineClass;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LineProfileTest {

    /** 行の種類を C（コード）・M（コメント）・B（空行）でつなぐ。 */
    private static String classes(String text) {
        return LineProfile.classify(text.getBytes(StandardCharsets.UTF_8)).lines().stream()
                .map(c -> c == LineClass.CODE ? "C" : c == LineClass.COMMENT ? "M" : "B")
                .collect(Collectors.joining());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "``|``",
        "a|C",
        "a\\n|C",
        "a\\r\\n\\rb\\n\\n|CBCB",
        " \\t\\f\\n\\u3000|BB",
        "// x\\nint a; // y\\n/* a */ int b;|MCC",
        "/* a\\n\\n b */ \\n/** c */|MBMM",
        "/*\\n*/ int a;|MC",
        "s = \"/*\";\\n// c|CM",
        "s = \"\\\\\"//\";\\n\\n|CB",
        "c = '\"'; // x\\n// y|CM",
        "c = '\\\\'';\\n/* z */|CM",
        "s = \"open\\n// c|CM",
        "s = \"\"\"  \\n  // text\\n\\n  \\\\\"\"\" x\\n  \"\"\";\\n// c|CCBCCM",
        "/* \" */\\n// '\\n|MM",
    })
    void 行を分ける(String text, String expected) {
        String source = text.replace("\\\\", "\0")
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\t", "\t")
                .replace("\\f", "\f")
                .replace("\\u3000", "\u3000")
                .replace("\0", "\\");
        assertThat(classes(source)).isEqualTo(expected);
    }

    @Test
    void 読めないバイトを置き換えて最初の行を覚える() {
        byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '/', '/', '\n', '/', '/', (byte) 0xFF, '\n'};
        LineProfile profile = LineProfile.classify(bytes);
        assertThat(profile.text()).isEqualTo("//\n//\uFFFD\n");
        assertThat(profile.firstInvalidLine()).isEqualTo(2);
        assertThat(profile.totals().comment()).isEqualTo(2);
    }

    @Test
    void 括弧の入れ子はコメントと文字列の外だけを数える() {
        LineProfile profile = LineProfile.classify("))((a[\"((((\"])) // ((((\n".getBytes(StandardCharsets.UTF_8));
        assertThat(profile.maxNesting()).isEqualTo(3);
    }
}
