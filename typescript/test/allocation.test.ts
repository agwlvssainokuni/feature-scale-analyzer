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
import { test } from "node:test";
import assert from "node:assert/strict";
import { allocate } from "../src/allocation/allocate.ts";
import type { Allocation, AllocationInput } from "../src/allocation/allocate.ts";
import { reconcile } from "../src/allocation/reconcile.ts";
import { LINE_KINDS, addLines, noLines } from "../src/core/amounts.ts";
import type { LineCounts, LineShares } from "../src/core/amounts.ts";
import { InternalError } from "../src/core/problems.ts";
import type { MeasuredFile } from "../src/source/codebase.ts";

type Lines = [code: number, comment?: number, blank?: number];
const lines = ([code, comment = 0, blank = 0]: Lines): LineCounts => ({ code, comment, blank });
const text = (shares: LineShares): string => LINE_KINDS.map((kind) => shares[kind].toString()).join(" ");

/** 単位の行と単位の外の行から、ファイルを作る。 */
function file(relativePath: string, units: Record<string, Lines>, outside: Lines, unattributed: Lines = [0], failure?: string): MeasuredFile {
  const totals = noLines();
  for (const part of [...Object.values(units), outside, unattributed]) addLines(totals, lines(part));
  return {
    relativePath,
    totals,
    units: Object.entries(units).map(([name, l]) => ({ signature: `${relativePath}#${name}`, relativePath, name, start: 0, end: 0, lines: lines(l) })),
    outside: lines(outside),
    unattributed: lines(unattributed),
    failure,
  };
}

function allocated(files: MeasuredFile[], features: Record<string, string[]>, declarations: AllocationInput["declarations"] = []): Allocation {
  const featuresByUnit = new Map<string, string[]>();
  for (const [id, units] of Object.entries(features)) for (const unit of units) featuresByUnit.set(unit, [...(featuresByUnit.get(unit) ?? []), id]);
  const unitCounts = new Map(Object.entries(features).map(([id, units]) => [id, units.length]));
  const allocation = allocate({ featureIds: Object.keys(features), files, declarations, reach: { unitCounts, featuresByUnit } });
  assert.equal(reconcile(allocation).isBalanced, true);
  return allocation;
}

/** 機能ごとの、直接到達・按分で受け取った分・暗黙の紐づけ。 */
const featuresOf = ({ features }: Allocation) => Object.fromEntries(features.map((f) => [f.featureId, [text(f.direct), text(f.shared), text(f.implicit)]]));

test("単位の行は到達した機能で等分し、単位の外の行は単位の行の行き先の比率で分ける", () => {
  const files = [file("format.ts", { compareName: [3], formatAmount: [3], formatName: [3] }, [1])];
  const result = allocated(files, { ORDERS: ["format.ts#formatAmount"], CUSTOMERS: ["format.ts#formatName"] });
  assert.deepEqual(result.features.map((f) => [f.featureId, text(f.total), f.reachedUnits]), [
    ["CUSTOMERS", "10/3 0 0", 1],
    ["ORDERS", "10/3 0 0", 1],
  ]);
  assert.deepEqual(featuresOf(result).ORDERS, ["3 0 0", "1/3 0 0", "0 0 0"]);
  assert.equal(text(result.buckets.UNREACHED), "10/3 0 0");

  const shared = allocated([file("a.ts", { a: [4, 1] }, [3])], { F: ["a.ts#a"], G: ["a.ts#a"], H: [] });
  assert.deepEqual(featuresOf(shared), { F: ["0 0 0", "7/2 1/2 0", "0 0 0"], G: ["0 0 0", "7/2 1/2 0", "0 0 0"], H: ["0 0 0", "0 0 0", "0 0 0"] });
});

test("単位の外の行は種類ごとの比率で分け、その種類の行が単位になければ code の比率、code もなければ未到達にする", () => {
  const byKind = allocated([file("a.ts", { a: [1, 3], b: [3, 1] }, [4, 4, 4])], { F: ["a.ts#a"] });
  assert.deepEqual([featuresOf(byKind).F, text(byKind.buckets.UNREACHED)], [["1 3 0", "1 3 1", "0 0 0"], "6 2 3"]);
  const noCode = allocated([file("b.ts", { a: [0, 1] }, [2, 2, 2])], { F: ["b.ts#a"] });
  assert.deepEqual([featuresOf(noCode).F, text(noCode.buckets.UNREACHED)], [["0 1 0", "0 2 0", "0 0 0"], "2 0 2"]);
});

test("単位のないファイルは、宣言の行を使う機能で等分し、残りを同じ比率で分ける。決まらない行は単位なしに入れる", () => {
  const files = [file("a.ts", { a: [1], b: [1] }, [0]), file("types.ts", {}, [8, 1]), file("empty.ts", {}, [2], [0, 1, 1])];
  const declarations = [
    { relativePath: "types.ts", name: "A", lines: lines([2]), usedBy: new Set(["a.ts#a", "a.ts#b"]) },
    { relativePath: "types.ts", name: "B", lines: lines([2]), usedBy: new Set<string>() },
    { relativePath: "types.ts", name: "C", lines: lines([2]), usedBy: new Set(["a.ts#b"]) },
  ];
  const result = allocated(files, { F: ["a.ts#a", "a.ts#b"], G: ["a.ts#a"] }, declarations);
  // A は両方で等分、C は F だけ。残りの code 2 行と comment 1 行は、F 3：G 1：単位なし 2 で分ける。
  assert.deepEqual(featuresOf(result), { F: ["1 0 0", "1/2 0 0", "4 1/2 0"], G: ["0 0 0", "1/2 0 0", "4/3 1/6 0"] });
  assert.deepEqual([text(result.buckets.NO_UNIT), text(result.buckets.UNATTRIBUTED), text(result.buckets.UNREACHED)], ["14/3 1/3 0", "0 1 1", "0 0 0"]);
});

test("解析できないファイルの行は、すべて解析不可に入れる", () => {
  const result = allocated([file("bad.ts", {}, [5, 1, 2], [0], "';' expected.")], { F: [] });
  assert.equal(text(result.buckets.UNPARSED), "5 1 2");
  assert.deepEqual(result.totals, lines([5, 1, 2]));
});

test("未到達のファイルは、未到達の code・comment・blank の多い順、パスの順に並べる", () => {
  const files = [file("a.ts", { x: [1], y: [2] }, [0]), file("b.ts", { x: [2, 1] }, [0]), file("c.ts", { x: [2] }, [0]), file("d.ts", { x: [9] }, [0])];
  const { unreachedFiles } = allocated(files, { F: ["d.ts#x", "a.ts#x"] });
  assert.deepEqual(unreachedFiles.map((f) => [f.relativePath, text(f.unreached), f.code, f.unitCount, f.unreachedUnits]), [
    ["b.ts", "2 1 0", 2, 1, ["x"]],
    ["a.ts", "2 0 0", 3, 2, ["y"]],
    ["c.ts", "2 0 0", 2, 1, ["x"]],
  ]);
});

test("行き先の合計が 1 行でも違えば、整合しない", () => {
  const allocation = allocated([file("a.ts", { a: [3] }, [0])], { F: ["a.ts#a"], G: ["a.ts#a"], H: ["a.ts#a"] });
  const broken = reconcile({ ...allocation, totals: lines([4]) });
  assert.deepEqual([broken.isBalanced, text(broken.difference), text(broken.sum)], [false, "1 0 0", "3 0 0"]);
});

test("四捨五入した表示の値の和が総量と違えば、その差を示す", () => {
  const { roundingGaps } = reconcile(allocated([file("a.ts", { a: [1, 3] }, [0])], { F: ["a.ts#a"], G: ["a.ts#a"], H: ["a.ts#a"] }));
  assert.deepEqual(roundingGaps, [{ kind: "code", shown: 99n, total: 1, difference: 1n }]);
});

test("計測した行より多い宣言の行や、定義にない機能への到達は、内部の誤りにする", () => {
  const isInternal = (e: unknown) => e instanceof InternalError;
  const reach = { unitCounts: new Map(), featuresByUnit: new Map([["a.ts#a", ["X"]]]) };
  assert.throws(() => allocate({ featureIds: ["F"], files: [file("a.ts", { a: [1] }, [0])], declarations: [], reach }), isInternal);
  const declarations = [{ relativePath: "t.ts", name: "T", lines: lines([2]), usedBy: new Set<string>() }];
  assert.throws(() => allocate({ featureIds: ["F"], files: [file("t.ts", {}, [1])], declarations, reach }), isInternal);
});
