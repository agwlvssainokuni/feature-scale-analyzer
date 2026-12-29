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

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

/** 分数の合計。分母ごとに分子を足しておき、取り出すときに一度だけ通分する（件数が多いときに約分をくり返さないため）。 */
public final class FractionSum {

    private final Map<BigInteger, BigInteger> numeratorByDenominator = new HashMap<>();

    public void add(Fraction value) {
        if (!value.isZero()) {
            numeratorByDenominator.merge(value.denominator(), value.numerator(), BigInteger::add);
        }
    }

    public Fraction total() {
        BigInteger common = BigInteger.ONE;
        for (BigInteger denominator : numeratorByDenominator.keySet()) {
            common = common.divide(common.gcd(denominator)).multiply(denominator);
        }
        BigInteger sum = BigInteger.ZERO;
        for (Map.Entry<BigInteger, BigInteger> entry : numeratorByDenominator.entrySet()) {
            sum = sum.add(entry.getValue().multiply(common.divide(entry.getKey())));
        }
        return new Fraction(sum, common);
    }
}
