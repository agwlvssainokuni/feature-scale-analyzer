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

/** 入力から来た値を、表示や記録に入れる前に加工する。 */
public final class DisplayText {

    private static final int MAX_CODE_POINTS = 200;

    private DisplayText() {}

    /** 長い値を切り、ターミナルの表示を壊す文字や向きを変える文字を {@code \\uXXXX} の形にする。null は空の文字列。 */
    public static String quote(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder text = new StringBuilder(Math.min(value.length(), MAX_CODE_POINTS) + 1);
        int count = 0;
        for (int i = 0; i < value.length(); ) {
            if (count++ == MAX_CODE_POINTS) {
                return text.append('…').toString();
            }
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            if (isUnsafe(codePoint)) {
                text.append(String.format("\\u%04X", codePoint));
            } else {
                text.appendCodePoint(codePoint);
            }
        }
        return text.toString();
    }

    private static boolean isUnsafe(int c) {
        return c <= 0x1F
                || (c >= 0x7F && c <= 0x9F)
                || c == 0x2028
                || c == 0x2029
                || c == 0x061C
                || c == 0x200E
                || c == 0x200F
                || (c >= 0x202A && c <= 0x202E)
                || (c >= 0x2066 && c <= 0x2069);
    }
}
