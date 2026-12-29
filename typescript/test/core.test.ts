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
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { Fraction, formatHundredths } from "../src/core/fraction.ts";
import { compareText, visible } from "../src/core/text.ts";
import { describeProblems } from "../src/core/problems.ts";

describe("分数", () => {
  test("いつも既約で、分母は正になる", () => {
    assert.equal(Fraction.of(6, 4).toString(), "3/2");
    assert.equal(Fraction.of(6, -4).toString(), "-3/2");
    assert.equal(Fraction.of(10, 5).toString(), "2");
    assert.equal(Fraction.of(0, 7).toString(), "0");
    assert.throws(() => Fraction.of(1, 0), /分母が 0/);
  });

  test("四則は正確な値になる", () => {
    const third = Fraction.of(1, 3);
    assert.ok(third.plus(third).plus(third).equals(Fraction.of(1)));
    assert.equal(third.minus(Fraction.of(1, 2)).toString(), "-1/6");
    assert.equal(third.times(Fraction.of(3, 4)).toString(), "1/4");
    assert.equal(third.dividedBy(Fraction.of(2, 3)).toString(), "1/2");
    assert.ok(third.compareTo(Fraction.of(1, 2)) < 0);
  });

  test("見せる値は小数第 2 位で四捨五入する", () => {
    assert.equal(Fraction.of(10, 3).toDisplay(), "3.33");
    assert.equal(Fraction.of(1, 200).toDisplay(), "0.01");
    assert.equal(Fraction.of(-1, 200).toDisplay(), "-0.01");
    assert.equal(Fraction.of(12).toDisplay(), "12.00");
    assert.equal(formatHundredths(-5n), "-0.05");
  });
});

describe("表示の加工", () => {
  test("危ない文字を見える形にし、長い値を切る", () => {
    assert.equal(visible("a\nb\u202ec"), "a\\u000Ab\\u202Ec");
    assert.equal(visible("あ".repeat(200)), "あ".repeat(200));
    assert.equal(visible("😀".repeat(201)), `${"😀".repeat(200)}…`);
  });

  test("文字列は符号の順に並べる", () => {
    assert.deepEqual(["b", "B", "a", "あ", "_"].sort(compareText), ["B", "_", "a", "b", "あ"]);
  });

  test("入力の誤りは 20 件まで見せ、残りは件数だけにする", () => {
    const text = describeProblems(Array.from({ length: 23 }, (_, i) => ({ reason: `理由${i}`, fix: "直す", line: i })));
    assert.equal(text.match(/^入力の誤り：/gm)?.length, 20);
    assert.match(text, /ほかに 3 件の入力の誤りがあります（最初の 20 件を表示しました）/);
  });
});
