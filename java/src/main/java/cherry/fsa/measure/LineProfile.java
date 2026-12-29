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

import cherry.fsa.core.LineClass;
import cherry.fsa.core.LineCounts;
import cherry.fsa.input.InputText;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 つのソースの、行ごとの分類。
 *
 * @param text BOM を除き、UTF-8 として読めないバイトを U+FFFD に置き換えた本文
 * @param lines 物理行ごとの種類
 * @param firstInvalidLine UTF-8 として読めないバイトがある最初の行。なければ null
 * @param maxNesting コメントと文字列の外の、開き括弧の最も深い入れ子
 */
public record LineProfile(
        String text, List<LineClass> lines, LineCounts totals, Integer firstInvalidLine, int maxNesting) {

    public static final LineProfile EMPTY = classify(new byte[0]);

    public static LineProfile classify(byte[] bytes) {
        int invalidAt = InputText.firstInvalidByte(bytes);
        Integer invalidLine = invalidAt < 0 ? null : InputText.lineOf(bytes, invalidAt);
        return new Classifier(InputText.decodeLenient(bytes)).run(invalidLine);
    }

    private enum State {
        NORMAL,
        BLOCK_COMMENT,
        STRING,
        CHARACTER,
        TEXT_BLOCK
    }

    /** 構文木を使わず、1 文字ずつ読んで分ける。構文の誤りがあるファイルでも行を数えられるようにするため。 */
    private static final class Classifier {
        private final String text;
        private final List<LineClass> lines = new ArrayList<>();
        private State state = State.NORMAL;
        private boolean code;
        private boolean comment;
        private int nesting;
        private int maxNesting;

        Classifier(String text) {
            this.text = text;
        }

        LineProfile run(Integer invalidLine) {
            int i = 0;
            while (i < text.length()) {
                char c = text.charAt(i);
                if (c == '\n' || c == '\r') {
                    endLine();
                    i += text.startsWith("\r\n", i) ? 2 : 1;
                } else {
                    i = step(i, c);
                }
            }
            // 最後の改行の後ろに文字があれば、その行も数える
            if (!text.isEmpty() && !isLineEnd(text.charAt(text.length() - 1))) {
                endLine();
            }
            LineCounts.Counter counter = new LineCounts.Counter();
            lines.forEach(counter::add);
            return new LineProfile(text, List.copyOf(lines), counter.toCounts(), invalidLine, maxNesting);
        }

        private void endLine() {
            lines.add(code ? LineClass.CODE : comment ? LineClass.COMMENT : LineClass.BLANK);
            code = false;
            comment = false;
            // 閉じていない文字列は、その行で終わったものとする（誤りは構文解析が見つける）
            if (state == State.STRING || state == State.CHARACTER) {
                state = State.NORMAL;
            }
        }

        /** 1 つの字句の断片を読み、次の位置を返す。 */
        private int step(int i, char c) {
            switch (state) {
                case BLOCK_COMMENT -> {
                    if (text.startsWith("*/", i)) {
                        comment = true;
                        state = State.NORMAL;
                        return i + 2;
                    }
                    comment |= !isSpace(c);
                    return i + 1;
                }
                case STRING, CHARACTER -> {
                    code = true;
                    if (c == '\\') {
                        return afterEscape(i);
                    }
                    if (c == (state == State.STRING ? '"' : '\'')) {
                        state = State.NORMAL;
                    }
                    return i + 1;
                }
                case TEXT_BLOCK -> {
                    if (c == '\\') {
                        code = true;
                        return afterEscape(i);
                    }
                    if (text.startsWith("\"\"\"", i)) {
                        code = true;
                        state = State.NORMAL;
                        return i + 3;
                    }
                    code |= !isSpace(c);
                    return i + 1;
                }
                default -> {
                    return normal(i, c);
                }
            }
        }

        private int normal(int i, char c) {
            if (text.startsWith("//", i)) {
                comment = true;
                return lineEnd(i);
            }
            if (text.startsWith("/*", i)) {
                comment = true;
                state = State.BLOCK_COMMENT;
                return i + 2;
            }
            if (isSpace(c)) {
                return i + 1;
            }
            code = true;
            switch (c) {
                case '"' -> {
                    int end = lineEnd(i);
                    if (text.startsWith("\"\"\"", i) && text.substring(i + 3, end).chars().allMatch(Classifier::isSpace)) {
                        state = State.TEXT_BLOCK;
                        return end;
                    }
                    state = State.STRING;
                }
                case '\'' -> state = State.CHARACTER;
                case '(', '{', '[' -> maxNesting = Math.max(maxNesting, ++nesting);
                case ')', '}', ']' -> nesting = Math.max(0, nesting - 1);
                default -> {
                    // 数えるだけの文字
                }
            }
            return i + 1;
        }

        /** {@code \} の次の 1 文字までを読む。行の終わりは越えない。 */
        private int afterEscape(int i) {
            boolean hasNext = i + 1 < text.length() && !isLineEnd(text.charAt(i + 1));
            return hasNext ? i + 2 : i + 1;
        }

        private int lineEnd(int from) {
            int end = from;
            while (end < text.length() && !isLineEnd(text.charAt(end))) {
                end++;
            }
            return end;
        }

        private static boolean isLineEnd(char c) {
            return c == '\n' || c == '\r';
        }

        private static boolean isSpace(int c) {
            return Character.isWhitespace(c) || Character.isSpaceChar(c);
        }
    }
}
