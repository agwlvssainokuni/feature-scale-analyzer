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

package cherry.fsa.graph;

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.graph.CallResolver.Outcome;
import cherry.fsa.measure.Structure;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** コールグラフを作る。{@link cherry.fsa.measure.DeepStack} のスレッドの上で動かす。 */
public final class CallGraphBuilder {

    private final Structure structure;
    private final List<Path> classpath;

    private final List<CallSite> callSites = new ArrayList<>();
    private final List<UnresolvedCall> unresolved = new ArrayList<>();
    private final List<Diagnostic> classpathDiagnostics = new ArrayList<>();
    private long externalCalls;

    private CallGraphBuilder(Structure structure, List<Path> classpath) {
        this.structure = structure;
        this.classpath = classpath;
    }

    public static CallGraph build(Structure structure, List<Path> classpath) {
        return new CallGraphBuilder(structure, classpath).build();
    }

    private CallGraph build() {
        List<MethodSignature> syntheticMethods;
        try (TypeResolution resolution = new TypeResolution(structure, classpath, classpathDiagnostics)) {
            TypeHierarchy hierarchy = new TypeHierarchy(structure, resolution);
            SyntheticMethods synthetic = new SyntheticMethods(structure, hierarchy);
            CallResolver resolver = new CallResolver(structure, resolution, hierarchy, synthetic);
            for (CallExpression call : CallCollector.collect(structure, hierarchy, synthetic)) {
                record(call, resolver.resolve(call));
            }
            syntheticMethods = synthetic.all();
        }
        callSites.sort(CallSite.ORDER);
        unresolved.sort(UnresolvedCall.ORDER);
        List<Diagnostic> diagnostics = new ArrayList<>(classpathDiagnostics);
        unresolved.forEach(call -> diagnostics.add(diagnosticOf(call)));
        return new CallGraph(
                List.copyOf(callSites),
                List.copyOf(unresolved),
                syntheticMethods,
                externalCalls,
                List.copyOf(diagnostics));
    }

    private void record(CallExpression call, Outcome outcome) {
        switch (outcome) {
            case Outcome.Calls calls -> {
                for (MethodSignature caller : call.callers()) {
                    for (MethodSignature target : calls.targets()) {
                        callSites.add(new CallSite(
                                call.relativePath(),
                                call.position().line,
                                call.position().column,
                                caller,
                                target,
                                calls.targets().size()));
                    }
                }
                if (!calls.isImplemented()) {
                    addUnresolved(call, UnresolvedReason.NO_IMPLEMENTATION, null);
                }
            }
            case Outcome.Unresolved failed -> addUnresolved(call, failed.reason(), failed.detail());
            case Outcome.External _ -> externalCalls++;
            case Outcome.Ignored _ -> {
                // 囲むメソッドの行としてすでに数えられるもの
            }
        }
    }

    private void addUnresolved(CallExpression call, UnresolvedReason reason, String detail) {
        String text = call.text();
        for (MethodSignature caller : call.callers()) {
            unresolved.add(new UnresolvedCall(
                    call.relativePath(),
                    call.position().line,
                    call.position().column,
                    caller,
                    text,
                    reason,
                    detail));
        }
    }

    private static Diagnostic diagnosticOf(UnresolvedCall call) {
        String message = call.reason() + (call.detail() == null ? "" : "(" + call.detail() + ")") + ": "
                + call.expression();
        return call.reason() == UnresolvedReason.NOT_IN_SOURCE
                ? Diagnostic.info(DiagnosticKind.CALL_UNRESOLVED, call.relativePath(), call.line(), message)
                : Diagnostic.warning(DiagnosticKind.CALL_UNRESOLVED, call.relativePath(), call.line(), message);
    }
}
