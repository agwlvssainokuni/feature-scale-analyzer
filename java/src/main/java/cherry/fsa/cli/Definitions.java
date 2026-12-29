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

import cherry.fsa.core.InputException;
import cherry.fsa.core.InputProblem;
import cherry.fsa.input.EntrypointDefinition;
import cherry.fsa.input.EntrypointDefinitionReader;
import cherry.fsa.input.PlatformRule;
import cherry.fsa.input.PlatformRuleReader;
import cherry.fsa.input.Problems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 利用者が書いた定義。
 *
 * @param entrypoints エントリポイント定義。ファイルが指定されなければ null
 * @param platformRules 基盤コード定義の規則。ファイルが指定されなければ空
 */
record Definitions(EntrypointDefinition entrypoints, List<PlatformRule> platformRules) {

    /** 指定された（null でない）ファイルを読む。2 つのファイルの誤りは、合わせて示す。 */
    static Definitions read(Path entrypointFile, Path platformFile) {
        List<InputProblem> problems = new ArrayList<>();
        EntrypointDefinition entrypoints = null;
        List<PlatformRule> rules = List.of();
        if (entrypointFile != null) {
            Problems found = new Problems(entrypointFile);
            entrypoints = EntrypointDefinitionReader.read(entrypointFile, found);
            problems.addAll(found.sorted());
        }
        if (platformFile != null) {
            Problems found = new Problems(platformFile);
            rules = PlatformRuleReader.read(platformFile, found);
            problems.addAll(found.sorted());
        }
        if (!problems.isEmpty()) {
            throw new InputException(problems);
        }
        return new Definitions(entrypoints, rules);
    }
}
