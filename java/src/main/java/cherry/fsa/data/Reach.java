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

package cherry.fsa.data;

import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ReachKind;
import java.util.List;

/**
 * 1 つの機能が 1 つのメソッドに到達した記録。
 *
 * @param callCount この機能が到達したメソッドからの呼び出し箇所の数
 * @param shortestPath 起点からこのメソッドまでの最短経路。途中に、ソースに書かれていないメソッドを含みうる
 */
public record Reach(
        String featureId,
        MethodSignature signature,
        ReachKind kind,
        int callCount,
        List<MethodSignature> shortestPath) {}
