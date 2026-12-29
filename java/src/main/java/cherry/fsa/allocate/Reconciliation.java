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
import cherry.fsa.core.LineClass;
import cherry.fsa.core.LineCounts;
import java.math.BigDecimal;
import java.util.List;

/**
 * 総量の整合の確かめ。丸める前の正確な値で比べる。
 *
 * @param grandTotal 計測したすべてのファイルの行数
 * @param sumOfTargets すべての機能と 4 つの枠の合計
 * @param difference {@code grandTotal - sumOfTargets}
 * @param roundingNotes 丸めた値を足すと全体と合わない行の種類
 */
public record Reconciliation(
        LineCounts grandTotal, LineAmounts sumOfTargets, LineAmounts difference, List<RoundingNote> roundingNotes) {

    /**
     * 表示の丸めによるずれ。整合の判定には影響しない。
     *
     * @param difference {@code total - displayedSum}
     */
    public record RoundingNote(LineClass lineClass, BigDecimal displayedSum, int total, BigDecimal difference) {}

    public boolean isOk() {
        return difference.isZero();
    }

    /** 出力に書く判定。 */
    public String status() {
        return isOk() ? "OK" : "NG";
    }
}
