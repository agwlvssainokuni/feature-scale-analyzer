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

package cherry.fsa.input;

import cherry.fsa.core.MethodSelector;
import java.util.List;

/**
 * 1 つの機能の定義。
 *
 * @param description 説明。なければ null
 * @param entrypoints Java の起点（定義に書いた順）。ほかの言語の起点だけの機能では空
 */
public record FeatureDefinition(String featureId, String description, List<MethodSelector> entrypoints) {

    public FeatureDefinition {
        entrypoints = List.copyOf(entrypoints);
    }
}
