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

import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Bucket;
import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.LineAmounts;
import java.util.List;
import java.util.Map;

/**
 * 按分の結果。
 *
 * @param shares 明細
 * @param features 機能ごとの規模（ID の順。何にも到達しない機能も含む）
 * @param buckets 枠ごとの行数。すべての枠を持つ
 * @param platformByRule 規則ごとに PLATFORM へ入った行数（id の順）。すべての規則を持つ
 */
public record Allocation(
        AllocationMode mode,
        List<Share> shares,
        List<FeatureSize> features,
        Map<Bucket, LineAmounts> buckets,
        Map<String, LineAmounts> platformByRule,
        Reconciliation reconciliation,
        List<Diagnostic> diagnostics) {}
