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

package cherry.fsa.scan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** {@code settings.gradle(.kts)} を実行せずに文字として読み、{@code include} に書かれた文字列の値だけを拾う。 */
final class GradleSettings {

    private static final Set<String> UNSUPPORTED = Set.of("includeBuild", "includeFlat", "projectDir");

    private enum Kind {
        WORD,
        STRING,
        SYMBOL,
        NEWLINE,
        END
    }

    private record Token(Kind kind, String text, int line) {
        boolean is(String symbol) {
            return kind == Kind.SYMBOL && text.equals(symbol);
        }
    }

    private final List<List<String>> includes = new ArrayList<>();
    private Integer firstUnreadableLine;

    private GradleSettings() {}

    /** 取り込むプロジェクト。{@code :a:b} を {@code [a, b]} の形で持つ。 */
    List<List<String>> includes() {
        return includes;
    }

    /** 拾えない書き方があった最初の行。なければ null。 */
    Integer firstUnreadableLine() {
        return firstUnreadableLine;
    }

    static GradleSettings parse(String text) {
        GradleSettings settings = new GradleSettings();
        settings.read(tokenize(text));
        return settings;
    }

    private void read(List<Token> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (token.kind() != Kind.WORD) {
                continue;
            }
            if (UNSUPPORTED.contains(token.text())) {
                unreadable(token.line());
            } else if (token.text().equals("include")) {
                i = arguments(tokens, i + 1);
            }
        }
    }

    /** include の引数を読み、最後に読んだ位置を返す。 */
    private int arguments(List<Token> tokens, int start) {
        boolean parenthesized = tokens.get(start).is("(");
        int depth = 0;
        int i = start;
        List<Token> argument = new ArrayList<>();
        for (; tokens.get(i).kind() != Kind.END; i++) {
            Token token = tokens.get(i);
            if (token.is("(") || token.is("[") || token.is("{")) {
                if (depth++ == 0 && parenthesized) {
                    continue;
                }
            } else if (token.is(")") || token.is("]") || token.is("}")) {
                if (--depth <= 0 && parenthesized) {
                    break;
                }
                if (depth < 0) {
                    break;
                }
            }
            boolean topLevel = depth == (parenthesized ? 1 : 0);
            if (topLevel && token.is(",")) {
                argument(argument);
                argument.clear();
            } else if (token.kind() == Kind.NEWLINE || token.is(";")) {
                // 括弧のない呼び出しは、カンマで終わらない行の終わりで終わる
                if (!parenthesized && depth == 0 && (token.is(";") || !tokens.get(i - 1).is(","))) {
                    break;
                }
            } else {
                argument.add(token);
            }
        }
        argument(argument);
        return Math.min(i, tokens.size() - 2);
    }

    private void argument(List<Token> argument) {
        if (argument.isEmpty()) {
            return;
        }
        Token first = argument.getFirst();
        if (argument.size() == 1 && first.kind() == Kind.STRING && first.text().indexOf('$') < 0) {
            String path = first.text().startsWith(":") ? first.text().substring(1) : first.text();
            List<String> segments = Arrays.asList(path.split(":", -1));
            if (!segments.contains("")) {
                includes.add(segments);
                return;
            }
        }
        unreadable(first.line());
    }

    private void unreadable(int line) {
        if (firstUnreadableLine == null || line < firstUnreadableLine) {
            firstUnreadableLine = line;
        }
    }

    private static List<Token> tokenize(String source) {
        String text = source.replace("\r\n", "\n").replace('\r', '\n');
        List<Token> tokens = new ArrayList<>();
        int line = 1;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            int start = i;
            int startLine = line;
            if (c == '\n') {
                tokens.add(new Token(Kind.NEWLINE, "\n", line++));
                i++;
                continue;
            } else if (text.startsWith("//", i)) {
                i = indexOrEnd(text, "\n", i);
                continue;
            } else if (text.startsWith("/*", i)) {
                i = Math.min(text.length(), indexOrEnd(text, "*/", i + 2) + 2);
            } else if (c == '"' || c == '\'') {
                String triple = String.valueOf(c).repeat(3);
                String quote = text.startsWith(triple, i) ? triple : String.valueOf(c);
                StringBuilder value = new StringBuilder();
                i = string(text, i + quote.length(), quote, value);
                tokens.add(new Token(Kind.STRING, value.toString(), startLine));
            } else if (Character.isJavaIdentifierStart(c)) {
                while (i < text.length() && Character.isJavaIdentifierPart(text.charAt(i))) {
                    i++;
                }
                tokens.add(new Token(Kind.WORD, text.substring(start, i), startLine));
                continue;
            } else {
                if (!Character.isWhitespace(c)) {
                    tokens.add(new Token(Kind.SYMBOL, String.valueOf(c), startLine));
                }
                i++;
                continue;
            }
            line += (int) text.substring(start, i).chars().filter(x -> x == '\n').count();
        }
        tokens.add(new Token(Kind.NEWLINE, "\n", line));
        tokens.add(new Token(Kind.END, "", line));
        return tokens;
    }

    /** 文字列を読み、閉じる引用符の次の位置を返す。1 行の文字列は、閉じていなくても行の終わりで終わらせる。 */
    private static int string(String text, int start, String quote, StringBuilder value) {
        int i = start;
        while (i < text.length() && !text.startsWith(quote, i)) {
            char c = text.charAt(i);
            if (c == '\n' && quote.length() == 1) {
                return i;
            }
            if (c == '\\' && i + 1 < text.length()) {
                i++;
                // \$ は $ そのものだが、拾えない書き方として扱っても安全なので区別しない
                c = text.charAt(i);
            }
            value.append(c);
            i++;
        }
        return Math.min(text.length(), i + quote.length());
    }

    private static int indexOrEnd(String text, String target, int from) {
        int index = text.indexOf(target, from);
        return index < 0 ? text.length() : index;
    }
}
