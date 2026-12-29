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

import java.util.regex.Pattern;

/** 対象ルートからの相対パス（{@code /} 区切り）の全体に当てる glob。OS によらず大文字と小文字を区別する。 */
public final class Glob {

    public static final String FIX = "対象ルートからの相対パスを / 区切りで書き、使えるのは **・*・? だけです（例：**/generated/**）。";

    private static final String FORBIDDEN = "[]{}\\";

    private final String text;
    private final Pattern pattern;

    private Glob(String text, Pattern pattern) {
        this.text = text;
        this.pattern = pattern;
    }

    /** 書き方の誤りの理由。正しければ null。 */
    public static String check(String text) {
        if (text.isBlank()) {
            return "glob が空です。";
        }
        for (char forbidden : FORBIDDEN.toCharArray()) {
            if (text.indexOf(forbidden) >= 0) {
                return "glob「" + DisplayText.quote(text) + "」に、使えない文字 " + forbidden + " があります。";
            }
        }
        for (String segment : text.split("/", -1)) {
            if (segment.isEmpty()) {
                return "glob「" + DisplayText.quote(text) + "」に空の段があります。";
            }
            if (segment.equals(".") || segment.equals("..")) {
                return "glob「" + DisplayText.quote(text) + "」に " + segment + " の段があります。";
            }
            if (segment.contains("**") && !segment.equals("**")) {
                return "glob「" + DisplayText.quote(text) + "」の ** が、段の一部になっています。";
            }
        }
        return null;
    }

    public static Glob parse(String text) {
        String problem = check(text);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        return new Glob(text, Pattern.compile(toRegex(text), Pattern.DOTALL));
    }

    private static String toRegex(String text) {
        String[] segments = text.split("/", -1);
        StringBuilder regex = new StringBuilder();
        // 直前に「/ で終わる 0 個以上のディレクトリ」を書いたか、先頭にいるときは、区切りの / を足さない
        boolean separated = true;
        for (int i = 0; i < segments.length; i++) {
            boolean last = i == segments.length - 1;
            if (segments[i].equals("**")) {
                if (last) {
                    // a/** は a そのものにも当たる（ディレクトリをその名前で外せるように）
                    regex.append(separated ? ".*" : "(?:/.*)?");
                } else {
                    regex.append(separated ? "(?:[^/]+/)*" : "/(?:[^/]+/)*");
                    separated = true;
                }
                continue;
            }
            if (!separated) {
                regex.append('/');
            }
            appendSegment(regex, segments[i]);
            separated = false;
        }
        return regex.toString();
    }

    private static void appendSegment(StringBuilder regex, String segment) {
        segment.codePoints().forEach(c -> {
            switch (c) {
                case '*' -> regex.append("[^/]*");
                case '?' -> regex.append("[^/]");
                default -> regex.append(Pattern.quote(Character.toString(c)));
            }
        });
    }

    public boolean matches(String relativePath) {
        return pattern.matcher(relativePath).matches();
    }

    @Override
    public String toString() {
        return text;
    }
}
