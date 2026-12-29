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

package cherry.fsa.reach;

import cherry.fsa.core.MethodSelector;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.Reach;
import cherry.fsa.graph.CallGraph;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.reach.ReachResult.MissingEntrypoint;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 機能ごとに、起点からコールグラフをたどって到達するメソッドを求める。 */
public final class ReachabilityAnalyzer {

    private ReachabilityAnalyzer() {}

    /** @param features 機能（ID の順） */
    public static ReachResult analyze(Structure structure, CallGraph graph, List<FeatureDefinition> features) {
        CallNetwork network = new CallNetwork(structure, graph);
        // 重なりを区別したメソッドは、型の名前に場所が付くので、どのセレクタにも当てはまらない
        Map<String, List<MethodSignature>> methodsByName = new HashMap<>();
        for (MethodUnit method : structure.methods()) {
            MethodSignature signature = method.signature();
            methodsByName
                    .computeIfAbsent(signature.declaringType() + "#" + signature.name(), key -> new ArrayList<>())
                    .add(signature);
        }
        List<Reach> reaches = new ArrayList<>();
        List<MissingEntrypoint> missing = new ArrayList<>();
        for (FeatureDefinition feature : features) {
            FeatureTraversal traversal = new FeatureTraversal(network);
            for (MethodSelector selector : feature.entrypoints()) {
                List<MethodSignature> matching =
                        methodsByName.getOrDefault(selector.declaringType() + "#" + selector.name(), List.of()).stream()
                                .filter(selector::matches)
                                .toList();
                matching.forEach(traversal::addEntrypoint);
                if (matching.isEmpty()) {
                    missing.add(new MissingEntrypoint(feature.featureId(), selector));
                }
            }
            reaches.addAll(traversal.run(feature.featureId()));
        }
        return new ReachResult(List.copyOf(reaches), List.copyOf(missing));
    }
}
