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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class FractionTest {

    @Test
    void 約分し分母を正にそろえる() {
        assertThat(Fraction.of(6, 4)).hasToString("3/2").isEqualTo(Fraction.of(-3, -2));
        assertThat(Fraction.of(4, 2)).hasToString("2");
        assertThat(Fraction.of(0, 5)).isEqualTo(Fraction.ZERO).hasToString("0");
        assertThatThrownBy(() -> Fraction.of(1, 0)).isInstanceOf(InternalException.class);
    }

    @Test
    void 四則演算は誤差を出さない() {
        Fraction third = Fraction.of(1, 3);
        assertThat(third.plus(third).plus(third)).isEqualTo(Fraction.ONE);
        assertThat(Fraction.ONE.minus(third)).isEqualTo(Fraction.of(2, 3));
        assertThat(Fraction.of(6).times(Fraction.of(3, 2)).dividedBy(Fraction.of(10))).isEqualTo(Fraction.of(9, 10));
    }

    @Test
    void 表示の値は小数第2位で四捨五入する() {
        assertThat(Fraction.of(1, 200).rounded()).hasToString("0.01");
        assertThat(Fraction.of(2, 3).rounded()).hasToString("0.67");
        assertThat(Fraction.of(5).rounded()).hasToString("5.00");
    }

    @Test
    void 分母の違う値の合計をまとめて求める() {
        FractionSum sum = new FractionSum();
        for (int i = 1; i <= 6; i++) {
            sum.add(Fraction.of(1, i));
        }
        assertThat(sum.total()).isEqualTo(Fraction.of(49, 20));
        assertThat(new FractionSum().total()).isEqualTo(Fraction.ZERO);
    }
}
