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

import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ReachKind;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.Reach;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;

/** 1 つの機能の幅優先の探索。同じ距離ではシグネチャの順に進めるので、最短経路が一意に決まる。 */
final class FeatureTraversal {

    private record Visit(MethodSignature method, int distance, Visit previous, ReachKind kind) {}

    private static final Comparator<Visit> ORDER =
            Comparator.comparingInt(Visit::distance).thenComparing(Visit::method);

    private final CallNetwork network;
    private final Map<MethodSignature, Visit> visits = new TreeMap<>();
    private final PriorityQueue<Visit> queue = new PriorityQueue<>(ORDER);
    /** 型ごとの、起点か呼び出しで到達した最も近いメソッド。暗黙の紐づけで足したものは入れない。 */
    private final Map<String, Visit> nearestByType = new HashMap<>();

    FeatureTraversal(CallNetwork network) {
        this.network = network;
    }

    void addEntrypoint(MethodSignature method) {
        visit(method, 0, null, ReachKind.ENTRY_POINT);
    }

    private void visit(MethodSignature method, int distance, Visit previous, ReachKind kind) {
        if (visits.containsKey(method)) {
            return;
        }
        Visit visit = new Visit(method, distance, previous, kind);
        visits.put(method, visit);
        queue.add(visit);
        if (kind != ReachKind.IMPLICIT_CLASS_FALLBACK && network.isSourceMethod(method)) {
            nearestByType.merge(method.declaringType(), visit, (a, b) -> ORDER.compare(a, b) <= 0 ? a : b);
        }
    }

    List<Reach> run(String featureId) {
        do {
            follow();
            linkImplicitMethods();
        } while (!queue.isEmpty());

        Map<MethodSignature, Integer> callCounts = new HashMap<>();
        for (MethodSignature caller : visits.keySet()) {
            for (CallSite call : network.callsFrom(caller)) {
                callCounts.merge(call.callee(), 1, Integer::sum);
            }
        }
        return visits.values().stream()
                .filter(visit -> network.isSourceMethod(visit.method()))
                .map(visit -> new Reach(
                        featureId,
                        visit.method(),
                        visit.kind(),
                        callCounts.getOrDefault(visit.method(), 0),
                        path(visit)))
                .toList();
    }

    private void follow() {
        while (!queue.isEmpty()) {
            Visit current = queue.remove();
            for (MethodSignature next : network.next(current.method())) {
                visit(next, current.distance() + 1, current, ReachKind.DIRECT);
            }
        }
    }

    /** フレームワークが呼ぶはずのメソッドを、同じ型を使うこの機能に足す。 */
    private void linkImplicitMethods() {
        nearestByType.forEach((type, nearest) -> {
            for (MethodSignature method : network.uncalledImplicitMethods(type)) {
                visit(method, nearest.distance() + 1, nearest, ReachKind.IMPLICIT_CLASS_FALLBACK);
            }
        });
    }

    private static List<MethodSignature> path(Visit visit) {
        List<MethodSignature> path = new ArrayList<>();
        for (Visit step = visit; step != null; step = step.previous()) {
            path.add(step.method());
        }
        Collections.reverse(path);
        return List.copyOf(path);
    }
}
