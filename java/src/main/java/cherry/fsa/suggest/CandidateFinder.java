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

package cherry.fsa.suggest;

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** アノテーションと親の型から、エントリポイントの候補を拾う。 */
public final class CandidateFinder {

    private static final Set<String> CONTROLLERS = Set.of(
            "org.springframework.stereotype.Controller", "org.springframework.web.bind.annotation.RestController");
    private static final Set<String> EVENT_LISTENERS = Set.of(
            "org.springframework.context.event.EventListener",
            "org.springframework.transaction.event.TransactionalEventListener");
    private static final Set<String> SCHEDULES = Set.of(
            "org.springframework.scheduling.annotation.Scheduled",
            "org.springframework.scheduling.annotation.Schedules");
    /** 起動時に動く {@code run} の引数から、それを決めるインターフェースを引く表。 */
    private static final Map<List<String>, String> RUNNERS = Map.of(
            List.of("java.lang.String[]"), "org.springframework.boot.CommandLineRunner",
            List.of("org.springframework.boot.ApplicationArguments"), "org.springframework.boot.ApplicationRunner");

    private record Found(MethodSignature signature, String typeName, TriggerKind kind, String description) {}

    private final Structure structure;
    private final AnnotationIndex annotations;
    private final RequestMappings mappings;
    private final Map<String, TypeUnit> types = new HashMap<>();

    private CandidateFinder(Structure structure) {
        this.structure = structure;
        this.annotations = new AnnotationIndex(structure);
        this.mappings = new RequestMappings(annotations);
        structure.types().forEach(type -> types.put(type.fqcn(), type));
    }

    /** @return シグネチャの順 */
    public static List<Candidate> find(Structure structure) {
        return new CandidateFinder(structure).find();
    }

    private List<Candidate> find() {
        List<Found> found = new ArrayList<>();
        for (MethodUnit method : structure.methods()) {
            TypeUnit type = types.get(method.signature().declaringType());
            if (type != null && method.kind() == MethodUnit.Kind.METHOD && method.hasBody()) {
                Found candidate = classify(method, type);
                if (candidate != null) {
                    found.add(candidate);
                }
            }
        }
        List<String> ids = FeatureIds.assign(found.stream()
                .map(f -> FeatureIds.base(f.typeName(), f.signature().name()))
                .toList());
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) {
            Found f = found.get(i);
            candidates.add(new Candidate(f.signature(), f.kind(), ids.get(i), DisplayText.quote(f.description())));
        }
        return candidates;
    }

    private Found classify(MethodUnit method, TypeUnit type) {
        AnnotationIndex.Match mapping = annotations.find(method.node(), RequestMappings.ANNOTATIONS);
        if (mapping != null && annotations.find(type.node(), CONTROLLERS) != null) {
            return found(method, type, TriggerKind.REQUEST_MAPPING, mappings.describe(mapping, type.node()));
        }
        AnnotationIndex.Match listener = annotations.find(method.node(), EVENT_LISTENERS);
        if (listener != null) {
            return found(method, type, TriggerKind.EVENT_LISTENER, "@" + simpleName(listener.written()));
        }
        AnnotationIndex.Match schedule = annotations.find(method.node(), SCHEDULES);
        if (schedule != null) {
            return found(method, type, TriggerKind.SCHEDULED, "@" + simpleName(schedule.written()));
        }
        String runner = RUNNERS.get(method.signature().parameterTypes());
        if (runner != null
                && method.signature().name().equals("run")
                && !method.isStatic()
                && !type.isInterface()
                && isSubtype(type, runner)) {
            return found(method, type, TriggerKind.RUNNER, simpleName(runner));
        }
        return null;
    }

    private static Found found(MethodUnit method, TypeUnit type, TriggerKind kind, String description) {
        return new Found(method.signature(), simpleName(type.declaredName()), kind, description);
    }

    private boolean isSubtype(TypeUnit type, String target) {
        Set<String> visited = new HashSet<>();
        Deque<String> waiting = new ArrayDeque<>(type.supertypes());
        while (!waiting.isEmpty()) {
            String name = waiting.removeFirst();
            if (name.equals(target)) {
                return true;
            }
            if (visited.add(name) && types.containsKey(name)) {
                waiting.addAll(types.get(name).supertypes());
            }
        }
        return false;
    }

    static String simpleName(String fqcn) {
        return fqcn.substring(Math.max(fqcn.lastIndexOf('.'), fqcn.lastIndexOf('$')) + 1);
    }
}
