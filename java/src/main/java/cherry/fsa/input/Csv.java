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

import java.util.ArrayList;
import java.util.List;

/** RFC 4180 の引用の規則で CSV を読む。 */
final class Csv {

    /** @param line 行の始まり（引用の中の改行も数えた、ファイルの行） */
    record Row(int line, List<String> values) {}

    static final class FormatException extends Exception {
        private final int line;

        private FormatException(int line, String message) {
            super(message);
            this.line = line;
        }

        int line() {
            return line;
        }
    }

    private final String text;
    private int position;
    private int line = 1;

    private Csv(String text) {
        this.text = text;
    }

    static List<Row> parse(String text) throws FormatException {
        // 改行の種類の違いは行の数え方に影響しないよう、先にそろえる
        Csv csv = new Csv(text.replace("\r\n", "\n").replace('\r', '\n'));
        List<Row> rows = new ArrayList<>();
        while (csv.position < csv.text.length()) {
            rows.add(csv.row());
        }
        return rows;
    }

    private Row row() throws FormatException {
        int start = line;
        List<String> values = new ArrayList<>();
        while (true) {
            values.add(peek() == '"' ? quoted() : plain());
            int next = peek();
            if (next == ',') {
                position++;
            } else {
                if (next == '\n') {
                    position++;
                    line++;
                }
                return new Row(start, values);
            }
        }
    }

    private String plain() {
        int start = position;
        while (peek() != ',' && peek() != '\n' && peek() != -1) {
            position++;
        }
        return text.substring(start, position);
    }

    private String quoted() throws FormatException {
        int start = line;
        StringBuilder value = new StringBuilder();
        position++;
        while (true) {
            int c = peek();
            if (c == -1) {
                throw new FormatException(start, "二重引用符が閉じていません");
            }
            position++;
            if (c == '"') {
                if (peek() != '"') {
                    break;
                }
                position++;
            } else if (c == '\n') {
                line++;
            }
            value.append((char) c);
        }
        if (peek() != ',' && peek() != '\n' && peek() != -1) {
            throw new FormatException(line, "閉じる二重引用符の後ろに余分な文字があります");
        }
        return value.toString();
    }

    private int peek() {
        return position < text.length() ? text.charAt(position) : -1;
    }
}
