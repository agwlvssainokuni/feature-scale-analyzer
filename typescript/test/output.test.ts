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
import { BUCKETS } from "../src/allocation/allocate.ts";
import type { Allocation, Share } from "../src/allocation/allocate.ts";
import type { Reconciliation } from "../src/allocation/reconcile.ts";
import { MarkdownWriter, codeSpan, number, text } from "../src/output/markdown.ts";
import { renderReconciliation, renderResults, renderUnresolved } from "../src/output/results.ts";
import { createRunDirectory, formatTime, writeResult } from "../src/output/runDirectory.ts";
import { renderCsv, renderJson, renderJsonLines } from "../src/output/table.ts";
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

/** 1 つの機能 F と、基盤の枠だけの按分の結果。 */
function allocationOf(code: Fraction, more: Partial<Allocation> = {}): Allocation {
  const lines = { ...noShares(), code };
  const buckets = Object.fromEntries(BUCKETS.map((bucket) => [bucket, noShares()])) as Allocation["buckets"];
  const byKind = { DIRECT: noShares(), ALLOCATED: lines, IMPLICIT: noShares() };
  return { mode: "EQUAL_REACH", shares: [], features: [{ featureId: "F", byKind, total: lines, reachedUnits: 2 }], buckets, platform: [], unreachedFiles: [], totals: { ...noLines(), code: 1 }, ...more };
}

const unbalanced = (code: Fraction): Reconciliation => ({
  isBalanced: false,
  destinations: [{ featureId: "F", bucket: null, shares: { ...noShares(), code } }, { featureId: null, bucket: "NO_UNIT", shares: noShares() }],
  sum: { ...noShares(), code },
  difference: { ...noShares(), code: Fraction.of(2, 3) },
  roundingGaps: [{ kind: "code", shown: 33n, total: 1, difference: 67n }],
});

test("総量の整合の JSON は、行の数を正確な分数の文字列で書く", () => {
  const code = Fraction.of(1, 3);
  assert.deepEqual(JSON.parse(renderReconciliation("id", allocationOf(code), unbalanced(code))), {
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

describe("計測の結果のデータ", () => {
  test("分数は文字列で書き、CSV は値を引用して、式と読まれる文字列に ' を付ける", () => {
    const row = { a: Fraction.of(-1, 3), b: -1, c: null, d: '=1,"2"', e: "x\ny", f: { g: Fraction.of(2) } };
    assert.equal(renderJsonLines([row, { a: 1 }]), '{"a":"-1/3","b":-1,"c":null,"d":"=1,\\"2\\"","e":"x\\ny","f":{"g":"2"}}\n{"a":1}\n');
    assert.equal(renderJson([Fraction.of(1, 2)]), '[\n  "1/2"\n]\n');
    assert.deepEqual(renderCsv(["a", "b", "c", "d", "e"], [row]), { text: 'a,b,c,d,e\n-1/3,-1,,"\'=1,""2""","x\ny"\n', guarded: true });
    assert.deepEqual([renderJsonLines([]), renderCsv(["a"], [])], ["", { text: "a\n", guarded: false }]);
  });

  test("選んだ形式のファイルだけを作り、どの形式にも同じ値を書く", () => {
    const code = Fraction.of(10, 3);
    const share: Share = { featureId: "F", bucket: null, ruleId: null, relativePath: "+page.ts", signature: "+page.ts#a", kind: "ALLOCATED", scope: "IN_UNIT", lines: { ...noShares(), code } };
    const allocation = allocationOf(code, { shares: [share, { ...share, featureId: null, bucket: "PLATFORM", ruleId: "ui", kind: null, signature: null, scope: "WHOLE_FILE" }] });
    const render = (...formats: ("jsonl" | "json" | "csv" | "md")[]) => renderResults("id", allocation, unbalanced(code), formats);
    assert.deepEqual(render("md"), { files: [], csvGuarded: false });
    assert.deepEqual(render("jsonl", "json", "csv").files.map((f) => f.name), [...["features", "buckets", "shares"].flatMap((name) => [`result/${name}.jsonl`, `result/${name}.csv`]), "result/result.json"]);

    const { files, csvGuarded } = render("csv");
    assert.equal(csvGuarded, true);
    assert.deepEqual([files[0]!.content, files[2]!.content], [
      "runId,allocationMode,featureId,code,comment,blank,codeDisplay,commentDisplay,blankDisplay,directCode,allocatedCode,implicitCode,reachedUnitCount\nid,EQUAL_REACH,F,10/3,0,0,3.33,0,0,0,10/3,0,2\n",
      "runId,target,featureId,bucket,signature,relativePath,shareKind,matchedRuleId,code,comment,blank,lineScope\nid,FEATURE,F,,'+page.ts#a,'+page.ts,ALLOCATED,,10/3,0,0,IN_UNIT\nid,BUCKET,,PLATFORM,,'+page.ts,,ui,10/3,0,0,WHOLE_FILE\n",
    ]);
    const result = JSON.parse(render("json").files[0]!.content) as Record<string, any>;
    const lines = render("jsonl").files.map((f) => f.content.trimEnd().split("\n").map((line) => JSON.parse(line) as unknown));
    assert.deepEqual([result.features, result.buckets, result.shares], lines);
    assert.deepEqual([result.reconciliation.status, result.features[0].allocatedComment, result.shares[0].relativePath, result.buckets.length], ["NG", "0", "+page.ts", 5]);
  });
});
