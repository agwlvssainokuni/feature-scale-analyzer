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

import cherry.fsa.allocate.AllocationInput;
import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Diagnostic;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.input.PlatformRule;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 計測と到達解析の結果。これだけから按分と出力をやり直せる。
 *
 * @param rulesetVersion 計測したときのルールのバージョン
 */
public record IntermediateData(
        String rulesetVersion,
        List<FeatureDefinition> features,
        List<PlatformRule> platformRules,
        List<FileMeasure> files,
        List<TypeRecord> types,
        List<MethodRecord> methods,
        List<CallSite> callSites,
        List<UnresolvedCall> unresolved,
        List<Reach> reaches,
        List<Diagnostic> diagnostics) {

    /** 按分の入力。規則は、この実行で使うものを渡す。 */
    public AllocationInput toAllocationInput(AllocationMode mode) {
        return new AllocationInput(
                mode,
                features.stream().map(FeatureDefinition::featureId).toList(),
                files,
                methods,
                reaches,
                platformRules,
                types.stream().collect(Collectors.toMap(TypeRecord::fqcn, TypeRecord::annotations, (a, b) -> a)));
    }

    public List<FileMeasure> unparsedFiles() {
        return files.stream().filter(file -> !file.isParsed()).toList();
    }
}
