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
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.UnresolvedCall;
import java.util.List;

/**
 * コールグラフ。
 *
 * @param syntheticMethods ソースに書かれていないが、呼び出しの端になるメソッド（シグネチャの順）
 * @param externalCallCount JDK と依存 JAR への呼び出しの式の数
 */
public record CallGraph(
        List<CallSite> callSites,
        List<UnresolvedCall> unresolved,
        List<MethodSignature> syntheticMethods,
        long externalCallCount,
        List<Diagnostic> diagnostics) {}
