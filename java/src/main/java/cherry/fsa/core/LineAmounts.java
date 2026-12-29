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

package cherry.fsa.core;

import java.util.function.Function;

/** 行の種類ごとの、按分した行数。 */
public record LineAmounts(Fraction code, Fraction comment, Fraction blank) {

    public static final LineAmounts ZERO = new LineAmounts(Fraction.ZERO, Fraction.ZERO, Fraction.ZERO);

    public static LineAmounts of(LineCounts counts) {
        return byClass(lineClass -> Fraction.of(counts.get(lineClass)));
    }

    public static LineAmounts byClass(Function<LineClass, Fraction> value) {
        return new LineAmounts(
                value.apply(LineClass.CODE), value.apply(LineClass.COMMENT), value.apply(LineClass.BLANK));
    }

    public Fraction get(LineClass lineClass) {
        return switch (lineClass) {
            case CODE -> code;
            case COMMENT -> comment;
            case BLANK -> blank;
        };
    }

    public LineAmounts minus(LineAmounts other) {
        return byClass(lineClass -> get(lineClass).minus(other.get(lineClass)));
    }

    public LineAmounts times(Fraction ratio) {
        return byClass(lineClass -> get(lineClass).times(ratio));
    }

    public boolean isZero() {
        return code.isZero() && comment.isZero() && blank.isZero();
    }

    /** 行の種類ごとの合計。 */
    public static final class Sum {
        private final FractionSum code = new FractionSum();
        private final FractionSum comment = new FractionSum();
        private final FractionSum blank = new FractionSum();

        public void add(LineAmounts amounts) {
            code.add(amounts.code());
            comment.add(amounts.comment());
            blank.add(amounts.blank());
        }

        public LineAmounts total() {
            return new LineAmounts(code.total(), comment.total(), blank.total());
        }
    }
}
