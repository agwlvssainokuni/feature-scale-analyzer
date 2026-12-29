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

class DisplayTextTest {

    @Test
    void 制御文字と向きを変える文字を見える形にする() {
        assertThat(DisplayText.quote("a\n\t\u202Eb")).isEqualTo("a\\u000A\\u0009\\u202Eb");
        assertThat(DisplayText.quote(null)).isEmpty();
    }

    @Test
    void 長い値はコードポイントで200文字までにする() {
        assertThat(DisplayText.quote("😀".repeat(200))).isEqualTo("😀".repeat(200));
        assertThat(DisplayText.quote("😀".repeat(201))).isEqualTo("😀".repeat(200) + "…");
    }
}
