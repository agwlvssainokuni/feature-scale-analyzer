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

package cherry.fsa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void 日本語を表せる文字コードはそのまま使う() {
        for (Charset charset : new Charset[] {StandardCharsets.UTF_8, Charset.forName("windows-31j")}) {
            assertThat(Main.charset(charset)).isEqualTo(charset);
        }
    }

    @Test
    void 日本語を表せない文字コードならUTF8で書く() {
        for (String name : new String[] {"windows-1252", "IBM437", "US-ASCII"}) {
            assertThat(Main.charset(Charset.forName(name))).as(name).isEqualTo(StandardCharsets.UTF_8);
        }
    }
}
