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

import cherry.fsa.data.CallSite;
import cherry.fsa.measure.Structure;
import java.util.List;

/** 型の解決だけではたどれない呼び出しを補うための差し込み口。 */
@FunctionalInterface
public interface CallEdgeContributor {

    /** @param graph ソースから作ったグラフに、先に登録した部品の結果を足したもの */
    List<CallSite> contribute(Structure structure, CallGraph graph);
}
