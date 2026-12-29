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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputProblem;
import cherry.fsa.input.Language;
import cherry.fsa.report.Message;
import java.io.PrintWriter;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** 標準出力と標準エラー。 */
final class Console {

    private static final int MAX_PROBLEMS = 20;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final PrintWriter out;
    private final PrintWriter err;
    private Language language = Language.JA;
    private boolean verbose;

    Console(PrintWriter out, PrintWriter err) {
        this.out = out;
        this.err = err;
    }

    PrintWriter out() {
        return out;
    }

    PrintWriter err() {
        return err;
    }

    Language language() {
        return language;
    }

    void language(Language value) {
        language = value;
    }

    boolean isVerbose() {
        return verbose;
    }

    void verbose(boolean value) {
        verbose = value;
    }

    /** 進み具合と要約。 */
    void print(Message message, Object... values) {
        out.println(message.text(language, values));
        out.flush();
    }

    /** 警告と、途中の失敗。値は入力から来ることがあるので加工する。 */
    void warn(Message message, Object... values) {
        Object[] shown = new Object[values.length];
        for (int i = 0; i < values.length; i++) {
            shown[i] = DisplayText.quote(values[i].toString());
        }
        error(message.text(language, shown));
    }

    void error(String line) {
        err.println(line);
        err.flush();
    }

    /** 詳しいログ。{@code --verbose} のときだけ書く。 */
    void log(Class<?> source, String message) {
        if (verbose) {
            error(LocalTime.now().format(TIME) + " DEBUG " + source.getName() + " - " + message);
        }
    }

    void problems(List<InputProblem> problems) {
        for (InputProblem problem : problems.subList(0, Math.min(problems.size(), MAX_PROBLEMS))) {
            error("入力の誤り：" + DisplayText.quote(problem.reason()));
            if (problem.file() != null) {
                error("  ファイル：" + DisplayText.quote(problem.file()));
            }
            if (problem.line() != null) {
                error("  行：" + problem.line());
            }
            if (problem.item() != null) {
                error("  項目：" + DisplayText.quote(problem.item()));
            }
            error("  直し方：" + DisplayText.quote(problem.fix()));
        }
        if (problems.size() > MAX_PROBLEMS) {
            error("ほかに " + (problems.size() - MAX_PROBLEMS) + " 件の入力の誤りがあります（最初の " + MAX_PROBLEMS + " 件を表示しました）。");
        }
    }
}
