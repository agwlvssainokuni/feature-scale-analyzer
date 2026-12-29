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

import java.util.List;
import java.util.Map;

/**
 * YAML か JSON を読んだ木の 1 つの節。
 *
 * @param line 始まりの行（1 から）
 * @param text 値の文字列。数と真偽値は書かれたままの文字
 * @param entries 対応表の中身（書かれた順）
 * @param items 並びの中身
 */
public record DocNode(Type type, int line, String text, Map<String, DocNode> entries, List<DocNode> items) {

    public enum Type {
        MAP,
        LIST,
        STRING,
        NUMBER,
        BOOLEAN,
        NULL,
        /** 誤りを記録済みで、値を読めない節。読む側は黙って飛ばす。 */
        BROKEN
    }

    static DocNode scalar(Type type, int line, String text) {
        return new DocNode(type, line, text, Map.of(), List.of());
    }

    static DocNode map(int line, Map<String, DocNode> entries) {
        return new DocNode(Type.MAP, line, null, entries, List.of());
    }

    static DocNode list(int line, List<DocNode> items) {
        return new DocNode(Type.LIST, line, null, Map.of(), items);
    }

    static DocNode broken(int line) {
        return scalar(Type.BROKEN, line, null);
    }

    public boolean is(Type expected) {
        return type == expected;
    }
}
