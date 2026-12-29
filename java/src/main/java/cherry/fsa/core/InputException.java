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

import java.util.List;

/** 利用者が直せる入力の誤り。終了コード 1 で終わる。 */
public class InputException extends RuntimeException {

    private final transient List<InputProblem> problems;

    public InputException(List<InputProblem> problems) {
        super(problems.isEmpty() ? "input error" : problems.getFirst().reason());
        this.problems = List.copyOf(problems);
    }

    public InputException(String file, Integer line, String item, String reason, String fix) {
        this(List.of(new InputProblem(file, line, item, reason, fix)));
    }

    public List<InputProblem> problems() {
        return problems;
    }
}
