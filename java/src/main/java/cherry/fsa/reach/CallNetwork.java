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

import cherry.fsa.core.ImplicitRole;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.CallSite;
import cherry.fsa.graph.CallGraph;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.TypeUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/** たどるための表。全機能で 1 つを使い回す。 */
final class CallNetwork {

    private final Set<MethodSignature> sourceMethods = new HashSet<>();
    private final Map<MethodSignature, List<CallSite>> callsByCaller = new HashMap<>();
    private final Map<String, MethodSignature> initializerByType = new HashMap<>();
    private final Map<String, String> superclassByType = new HashMap<>();
    private final Map<String, List<MethodSignature>> uncalledImplicitByType = new HashMap<>();
    private final Map<MethodSignature, List<MethodSignature>> nextCache = new HashMap<>();

    CallNetwork(Structure structure, CallGraph graph) {
        Set<MethodSignature> called = new HashSet<>();
        for (CallSite call : graph.callSites()) {
            callsByCaller
                    .computeIfAbsent(call.caller(), key -> new ArrayList<>())
                    .add(call);
            if (!call.caller().equals(call.callee())) {
                called.add(call.callee());
            }
        }
        graph.syntheticMethods().stream()
                .filter(MethodSignature::isStaticInitializer)
                .forEach(method -> initializerByType.put(method.declaringType(), method));
        collectSuperclasses(structure);
        for (MethodUnit method : structure.methods()) {
            MethodSignature signature = method.signature();
            sourceMethods.add(signature);
            boolean implicit = method.implicitRole() == ImplicitRole.GETTER_SETTER
                    || method.implicitRole() == ImplicitRole.INJECT_CONSTRUCTOR;
            if (implicit && !called.contains(signature)) {
                uncalledImplicitByType
                        .computeIfAbsent(signature.declaringType(), key -> new ArrayList<>())
                        .add(signature);
            }
        }
        uncalledImplicitByType.values().forEach(methods -> methods.sort(Comparator.naturalOrder()));
    }

    private void collectSuperclasses(Structure structure) {
        Map<String, TypeUnit> types = new HashMap<>();
        structure.types().forEach(type -> types.put(type.fqcn(), type));
        for (TypeUnit type : structure.types()) {
            boolean extendsClass = type.kind() == TypeUnit.Kind.CLASS || type.kind() == TypeUnit.Kind.ENUM_CONSTANT_BODY;
            if (extendsClass && !type.supertypes().isEmpty()) {
                // extends の型は必ず先頭にある
                TypeUnit parent = types.get(type.supertypes().getFirst());
                if (parent != null && !parent.isInterface()) {
                    superclassByType.put(type.fqcn(), parent.fqcn());
                }
            }
        }
    }

    boolean isSourceMethod(MethodSignature method) {
        return sourceMethods.contains(method);
    }

    List<CallSite> callsFrom(MethodSignature caller) {
        return callsByCaller.getOrDefault(caller, List.of());
    }

    /**
     * ソースに呼び出し元がない getter・setter と DI のコンストラクタ（シグネチャの順）。到達していない呼び出し元でも、
     * あればここには入らない。
     */
    List<MethodSignature> uncalledImplicitMethods(String type) {
        return uncalledImplicitByType.getOrDefault(type, List.of());
    }

    /** たどる先（シグネチャの順）。呼び出し先と、クラスを使うと動く static の初期化。 */
    List<MethodSignature> next(MethodSignature method) {
        return nextCache.computeIfAbsent(method, key -> {
            Stream<MethodSignature> callees = callsFrom(key).stream().map(CallSite::callee);
            return List.copyOf(
                    Stream.concat(callees, Stream.ofNullable(initializerRunBy(key)))
                            .collect(TreeSet::new, Set::add, Set::addAll));
        });
    }

    private MethodSignature initializerRunBy(MethodSignature method) {
        String type = method.declaringType();
        // クラスの初期化は、親のクラスの初期化を先に動かす
        return initializerByType.get(method.isStaticInitializer() ? superclassByType.get(type) : type);
    }
}
