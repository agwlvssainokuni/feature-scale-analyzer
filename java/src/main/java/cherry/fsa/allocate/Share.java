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

import cherry.fsa.core.Bucket;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.LineScope;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ShareKind;
import java.util.Comparator;

/**
 * 按分の明細。どの行が、どの機能か枠へ、どれだけ入ったか。
 *
 * @param featureId 行き先の機能。枠へ入ったなら null
 * @param bucket 行き先の枠。機能へ入ったなら null
 * @param signature 行の持ち主のメソッド。メソッドの中の行でなければ null
 * @param kind 機能へ入った行の内訳。枠へ入ったなら null
 * @param ruleId 当てはまった基盤コード定義の規則。PLATFORM でなければ null
 */
public record Share(
        String featureId,
        Bucket bucket,
        MethodSignature signature,
        String relativePath,
        ShareKind kind,
        String ruleId,
        LineAmounts amounts,
        LineScope scope) {

    static final Comparator<Share> ORDER = Comparator.comparing(
                    Share::featureId, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Share::bucket, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Share::relativePath)
            .thenComparing(Share::signature, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Share::scope)
            .thenComparing(Share::ruleId, Comparator.nullsFirst(Comparator.naturalOrder()));
}
