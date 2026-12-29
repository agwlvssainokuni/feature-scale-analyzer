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
import fs from "node:fs";
import path from "node:path";
import { InputError, InternalError } from "../src/core/problems.ts";
import { renderReconciliation, renderUnresolved } from "../src/output/json.ts";
import { MarkdownWriter, codeSpan, number, text } from "../src/output/markdown.ts";
import { createRunDirectory, formatTime, writeResult } from "../src/output/runDirectory.ts";
import { noLines, noShares } from "../src/core/amounts.ts";
import { Fraction } from "../src/core/fraction.ts";
import { problemsOf, temporaryDirectory } from "./helpers.ts";

const TIME = new Date("2026-12-05T10:00:00.987Z");

describe("実行のディレクトリ", () => {
  test("名前は開始時刻と乱数。既にある名前なら、別の乱数で作り直す", () => {
    const output = path.join(temporaryDirectory(), "a", "b");
    const random = [1, 1, 2];
    const create = () => createRunDirectory(output, "out", TIME, () => new Uint8Array([0x1a, 0x2b, 0, random.shift()!]));
    const first = create();
    writeResult(first, "result/x.json", "1");
    assert.deepEqual([first.runId, create().runId, first.path], ["20261205T100000Z-1a2b0001", "20261205T100000Z-1a2b0002", path.join(output, "20261205T100000Z-1a2b0001")]);
    assert.equal(fs.readFileSync(path.join(first.path, "result", "x.json"), "utf8"), "1");
    assert.throws(() => writeResult(first, "result/x.json", "2"));
    assert.equal(formatTime(TIME), "2026-12-05T10:00:00Z");
  });

  test("重なり続ければ内部の誤り、出力先を作れなければ入力の誤り", () => {
    const output = temporaryDirectory();
    const create = (at: string) => createRunDirectory(at, "out", TIME, () => new Uint8Array(4));
    create(output);
    assert.throws(() => create(output), (e) => e instanceof InternalError);
    fs.writeFileSync(path.join(output, "file"), "");
    assert.deepEqual(problemsOf(() => create(path.join(output, "file"))).map((p) => [p.item, p.file]), [["--output-dir", "out"]]);
    assert.throws(() => create(path.join(output, "file", "x")), (e) => e instanceof InputError);
  });
});

describe("Markdown", () => {
  test("表・箇条書き・見出しの間を 1 行空ける", () => {
    const out = new MarkdownWriter();
    out.heading(2, "題");
    out.table([text("名前"), number("数")], [["a|b", 1], ["c\\|d", 2], ["改\n行", 3]]);
    out.list(["一", ["中"], "二"]);
    assert.equal(out.toString(), "## 題\n\n| 名前 | 数 |\n| --- | ---: |\n| a\\|b | 1 |\n| c\\\\\\|d | 2 |\n| 改\\u000A行 | 3 |\n\n- 一\n  - 中\n- 二\n");
  });

  test("コードの範囲は、中のバッククォートより長い並びで囲む", () => {
    assert.deepEqual([codeSpan("a*"), codeSpan("a`b"), codeSpan("``")], ["`a*`", "`` a`b ``", "``` `` ```"]);
  });
});

test("未解決の呼び出しの JSON は、キーの順を決めて 2 つの空白で字下げする。0 件なら空の配列", () => {
  assert.equal(renderUnresolved([]), "[]\n");
  const call = { expression: "f|g()", caller: "a.ts#a", column: 3, line: 2, path: "a.ts", reason: "DYNAMIC" as const };
  assert.equal(
    renderUnresolved([call]),
    '[\n  {\n    "reason": "DYNAMIC",\n    "path": "a.ts",\n    "line": 2,\n    "column": 3,\n    "caller": "a.ts#a",\n    "expression": "f|g()"\n  }\n]\n',
  );
});

test("総量の整合の JSON は、行の数を正確な分数の文字列で書く", () => {
  const shares = { ...noShares(), code: Fraction.of(1, 3) };
  const json = renderReconciliation("id", { ...noLines(), code: 1 }, {
    isBalanced: false,
    destinations: [{ featureId: "F", bucket: null, shares }, { featureId: null, bucket: "NO_UNIT", shares: noShares() }],
    sum: shares,
    difference: { ...noShares(), code: Fraction.of(2, 3) },
    roundingGaps: [{ kind: "code", shown: 33n, total: 1, difference: 67n }],
  });
  assert.deepEqual(JSON.parse(json), {
    runId: "id",
    status: "NG",
    grandTotals: { code: 1, comment: 0, blank: 0 },
    sumOfTargets: [
      { target: "FEATURE", featureId: "F", bucket: null, code: "1/3", comment: "0", blank: "0" },
      { target: "BUCKET", featureId: null, bucket: "NO_UNIT", code: "0", comment: "0", blank: "0" },
    ],
    diff: { code: "2/3", comment: "0", blank: "0" },
    displayRoundingNotes: [{ lineClass: "CODE", displayedSum: 0.33, total: 1, diff: 0.67 }],
  });
});
