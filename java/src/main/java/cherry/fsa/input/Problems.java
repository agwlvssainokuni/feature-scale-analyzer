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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputProblem;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 1 つのファイル（または引数）の誤りを、見つけたところで止めずに集める。 */
public final class Problems {

    private final String file;
    private final List<InputProblem> problems = new ArrayList<>();

    /** @param file 誤りの場所として示すファイル。引数の誤りなら null */
    public Problems(Path file) {
        this.file = file == null ? null : DisplayText.quote(file.toString());
    }

    public void add(Integer line, String item, String reason, String fix) {
        problems.add(new InputProblem(file, line, item, reason, fix));
    }

    public void addAll(List<InputProblem> others) {
        problems.addAll(others);
    }

    public boolean isEmpty() {
        return problems.isEmpty();
    }

    /** 行の順（行の決まらないものを先）に並べた誤り。 */
    public List<InputProblem> sorted() {
        return problems.stream()
                .sorted(Comparator.comparingInt(p -> p.line() == null ? 0 : p.line()))
                .toList();
    }
}
