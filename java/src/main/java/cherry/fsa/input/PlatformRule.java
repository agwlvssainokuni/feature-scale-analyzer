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

package cherry.fsa.input;

import cherry.fsa.core.InternalException;
import cherry.fsa.core.MethodSelector;
import java.util.Locale;

/**
 * 基盤コード定義の規則 1 つ。
 *
 * @param line 規則が始まる行。中間データから読んだ規則では 0
 */
public record PlatformRule(String ruleId, MatchBy matchBy, String pattern, int line) {

    public enum Granularity {
        FILE,
        CLASS,
        METHOD
    }

    /** 当て方。粒度は当て方から決まる。 */
    public enum MatchBy {
        GLOB(Granularity.FILE),
        FQCN(Granularity.CLASS),
        PACKAGE(Granularity.CLASS),
        SUFFIX(Granularity.CLASS),
        ANNOTATION(Granularity.CLASS),
        SIGNATURE(Granularity.METHOD);

        private final Granularity granularity;

        MatchBy(Granularity granularity) {
            this.granularity = granularity;
        }

        public Granularity granularity() {
            return granularity;
        }

        /** YAML・JSON で {@code class} の中に書くキー。 */
        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** SIGNATURE の規則のセレクタ。読み込みのときに形を確かめてある。 */
    public MethodSelector selector() {
        try {
            return MethodSelector.parse(pattern);
        } catch (MethodSelector.FormatException e) {
            throw new InternalException("invalid selector in platform rule " + ruleId, e);
        }
    }
}
