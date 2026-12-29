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

package cherry.fsa.allocate;

import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.ShareKind;
import java.util.Map;

/**
 * 1 つの機能の規模。
 *
 * @param byKind 内訳。すべての種類を持ち、足すと total になる
 * @param reachedMethodCount 到達したメソッドの数。基盤の枠に入ったメソッドも数える
 */
public record FeatureSize(
        String featureId, LineAmounts total, Map<ShareKind, LineAmounts> byKind, int reachedMethodCount) {}
