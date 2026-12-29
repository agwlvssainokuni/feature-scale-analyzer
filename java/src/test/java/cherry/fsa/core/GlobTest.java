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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class GlobTest {

    @ParameterizedTest
    @CsvSource({
        "**/build/**, build, true",
        "**/build/**, a/build, true",
        "**/build/**, a/build/x/Y.java, true",
        "**/build/**, a/building/Y.java, false",
        "**/common/**/*.java, common/A.java, true",
        "**/common/**/*.java, x/common/y/z/A.java, true",
        "*.java, a/A.java, false",
        "src/?.java, src/A.java, true",
        "src/?.java, src/AB.java, false",
        "a/**/b, a/b, true",
        "a/**/b, a/x/y/b, true",
        "**, any/path, true",
        "samples/**, samples/a/B.java, true",
        "Samples/**, samples/a/B.java, false",
        "a.b, axb, false",
    })
    void 相対パスの全体に当てる(String glob, String path, boolean expected) {
        assertThat(Glob.parse(glob).matches(path)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a//b", "/a", "a/", "a**", "a/**b", "[a]", "{a,b}", "a\\b", "./a", "../a"})
    void 書き方の誤りを見つける(String glob) {
        assertThat(Glob.check(glob)).isNotNull();
    }

    @Test
    void 正しい書き方なら理由はない() {
        assertThat(Glob.check("**/*.java")).isNull();
    }
}
