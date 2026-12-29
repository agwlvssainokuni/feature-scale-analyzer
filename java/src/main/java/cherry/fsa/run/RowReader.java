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

package cherry.fsa.run;

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.LineCounts;
import cherry.fsa.input.DocNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 中間データの 1 つのオブジェクトから、決まった形の値を取り出す。知らない項目は無視する。 */
final class RowReader {

    /** 値の誤り。その行は使わない。 */
    static final class BadRowException extends Exception {
        private final String item;

        BadRowException(String item, String reason) {
            super(reason);
            this.item = item;
        }

        String item() {
            return item;
        }
    }

    private final DocNode node;
    private final int line;

    /** @param line ファイルの中の行 */
    RowReader(DocNode node, int line) {
        this.node = node;
        this.line = line;
    }

    int line() {
        return line;
    }

    boolean has(String key) {
        return node.entries().containsKey(key);
    }

    /** 項目の行。項目がなければオブジェクトの行。 */
    int lineOf(String key) {
        return node.entries().getOrDefault(key, node).line();
    }

    private DocNode get(String key, DocNode.Type type, String expected) throws BadRowException {
        DocNode value = node.entries().get(key);
        if (value == null) {
            throw new BadRowException(key, "必須の項目がありません。");
        }
        if (!value.is(type)) {
            throw new BadRowException(key, expected + "ではありません。");
        }
        return value;
    }

    boolean isNull(String key) throws BadRowException {
        DocNode value = node.entries().get(key);
        if (value == null) {
            throw new BadRowException(key, "必須の項目がありません。");
        }
        return value.is(DocNode.Type.NULL);
    }

    String text(String key) throws BadRowException {
        return get(key, DocNode.Type.STRING, "文字列").text();
    }

    /** 文字列か null。 */
    String optionalText(String key) throws BadRowException {
        return isNull(key) ? null : text(key);
    }

    List<String> texts(String key) throws BadRowException {
        List<String> texts = new ArrayList<>();
        for (DocNode item : get(key, DocNode.Type.LIST, "並び").items()) {
            if (!item.is(DocNode.Type.STRING)) {
                throw new BadRowException(key, "文字列の並びではありません。");
            }
            texts.add(item.text());
        }
        return List.copyOf(texts);
    }

    boolean flag(String key) throws BadRowException {
        return Boolean.parseBoolean(get(key, DocNode.Type.BOOLEAN, "真偽値").text());
    }

    int number(String key, int minimum) throws BadRowException {
        String text = get(key, DocNode.Type.NUMBER, "整数").text();
        try {
            int number = Integer.parseInt(text);
            if (number >= minimum) {
                return number;
            }
        } catch (NumberFormatException e) {
            // 下でまとめて誤りにする
        }
        throw new BadRowException(key, "値 " + DisplayText.quote(text) + " が " + minimum + " 以上の整数ではありません。");
    }

    <E extends Enum<E>> E choice(String key, Class<E> type) throws BadRowException {
        String text = text(key);
        return Arrays.stream(type.getEnumConstants())
                .filter(constant -> constant.name().equals(text))
                .findFirst()
                .orElseThrow(() -> new BadRowException(key, "値「" + DisplayText.quote(text) + "」が正しくありません。"));
    }

    RowReader map(String key) throws BadRowException {
        return new RowReader(get(key, DocNode.Type.MAP, "対応表"), line);
    }

    LineCounts counts(String key) throws BadRowException {
        RowReader counts = map(key);
        try {
            return new LineCounts(counts.number("code", 0), counts.number("comment", 0), counts.number("blank", 0));
        } catch (BadRowException e) {
            throw new BadRowException(key + "." + e.item(), e.getMessage());
        }
    }
}
