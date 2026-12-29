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
import type { Visit } from "../src/reach/reach.ts";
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

/** `"a.ts#a*3"` は 3 か所から呼ばれる単位、`"a.ts#a!"` は起点。何も付けなければ 1 か所から呼ばれる単位。 */
function visitOf(featureId: string, text: string): Visit {
  const [, signature = "", isEntrypoint, count] = /^([^!*]+)(!?)(?:\*(\d+))?$/.exec(text) ?? [];
  return { featureId, signature, isEntrypoint: isEntrypoint === "!", callCount: Number(count ?? (isEntrypoint ? 0 : 1)) };
}

/** features は、機能ごとの到達した単位。 */
function allocated(files: MeasuredFile[], features: Record<string, string[]>, more: Partial<AllocationInput> = {}): Allocation {
  const visits = Object.entries(features).flatMap(([id, units]) => units.map((unit) => visitOf(id, unit)));
  const allocation = allocate({ mode: "EQUAL_REACH", featureIds: Object.keys(features), files, declarations: [], visits, platformRules: [], ...more });
  assert.equal(reconcile(allocation).isBalanced, true);
  return allocation;
}

/** 機能ごとの、直接到達・按分で受け取った分・暗黙の紐づけ。 */
const featuresOf = ({ features }: Allocation) => Object.fromEntries(features.map((f) => [f.featureId, [text(f.byKind.DIRECT), text(f.byKind.ALLOCATED), text(f.byKind.IMPLICIT)]]));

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
  const result = allocated(files, { F: ["a.ts#a", "a.ts#b"], G: ["a.ts#a"] }, { declarations });
  // A は両方で等分、C は F だけ。残りの code 2 行と comment 1 行は、F 3：G 1：単位なし 2 で分ける。
  assert.deepEqual(featuresOf(result), { F: ["1 0 0", "1/2 0 0", "4 1/2 0"], G: ["0 0 0", "1/2 0 0", "4/3 1/6 0"] });
  assert.deepEqual([text(result.buckets.NO_UNIT), text(result.buckets.UNATTRIBUTED), text(result.buckets.UNREACHED)], ["14/3 1/3 0", "0 1 1", "0 0 0"]);
});

test("CALL_COUNT では、機能ごとの呼び出しの数の比で分ける。起点には 1 を足す", () => {
  const files = [file("a.ts", { a: [6], b: [2] }, [4]), file("t.ts", {}, [4])];
  const declarations = [{ relativePath: "t.ts", name: "T", lines: lines([4]), usedBy: new Set(["a.ts#a"]) }];
  const features = { F: ["a.ts#a*3"], G: ["a.ts#a!*1", "a.ts#b*5"], H: ["a.ts#a!"] };
  const result = allocated(files, features, { mode: "CALL_COUNT", declarations });
  // a は F 3：G 2：H 1。単位の外の 4 行は、F 3：G 4：H 1 で分ける。宣言は呼び出しではないので、等分のまま。
  assert.deepEqual(featuresOf(result), { F: ["0 0 0", "9/2 0 0", "4/3 0 0"], G: ["2 0 0", "4 0 0", "4/3 0 0"], H: ["0 0 0", "3/2 0 0", "4/3 0 0"] });
  assert.deepEqual(featuresOf(allocated(files, features, { declarations })).F, ["0 0 0", "3 0 0", "4/3 0 0"]);
});

test("明細は、行き先・ファイル・単位・行のあるところごとに 1 件で、0 行のものは出さない", () => {
  const files = [file("b.ts", { x: [2], y: [2] }, [2], [0, 1]), file("t.ts", {}, [3]), file("bad.ts", {}, [1], [0], "誤り")];
  const declarations = [{ relativePath: "t.ts", name: "T", lines: lines([2]), usedBy: new Set(["b.ts#x"]) }];
  const { shares } = allocated(files, { G: ["b.ts#x"], F: ["b.ts#x"] }, { declarations });
  assert.deepEqual(
    shares.map((s) => [s.featureId ?? s.bucket, s.relativePath, s.signature, s.kind, s.scope, text(s.lines)].join(" ")),
    [
      ...["F", "G"].flatMap((id) => [
        `${id} b.ts  ALLOCATED OUTSIDE_UNIT 1/2 0 0`,
        `${id} b.ts b.ts#x ALLOCATED IN_UNIT 1 0 0`,
        `${id} t.ts  IMPLICIT OUTSIDE_UNIT 1/2 0 0`,
        `${id} t.ts t.ts#T IMPLICIT IN_DECLARATION 1 0 0`,
      ]),
      "UNREACHED b.ts   OUTSIDE_UNIT 1 0 0",
      "UNREACHED b.ts b.ts#y  IN_UNIT 2 0 0",
      "UNATTRIBUTED b.ts   UNATTRIBUTED 0 1 0",
      "UNPARSED bad.ts   WHOLE_FILE 1 0 0",
    ],
  );
});

test("基盤の規則に当たるファイルと単位は、到達によらず基盤に入れる。ファイルの規則、書いた順で最初の規則に数える", () => {
  const files = [file("a.ts", { a: [3], b: [1], c: [1] }, [5]), file("lib/x.ts", { x: [4] }, [1], [0, 1]), file("lib/bad.ts", {}, [2], [0], "誤り")];
  const platformRules = [
    { ruleId: "unit", kind: "unit", pattern: "lib/x.ts#x" },
    { ruleId: "a", kind: "unit", pattern: "a.ts#a" },
    { ruleId: "again", kind: "unit", pattern: "a.ts#a" },
    { ruleId: "lib", kind: "file", pattern: "lib/**" },
    { ruleId: "none", kind: "file", pattern: "none/**" },
  ] as const;
  const result = allocated(files, { F: ["a.ts#a", "a.ts#b", "lib/x.ts#x"] }, { platformRules });
  // a.ts の単位の外の 5 行は、基盤 3：F 1：未到達 1 で分ける。
  assert.deepEqual(result.platform.map((p) => [p.rule.ruleId, p.matched, text(p.lines)]), [["unit", 1, "0 0 0"], ["a", 1, "6 0 0"], ["again", 1, "0 0 0"], ["lib", 2, "7 1 0"], ["none", 0, "0 0 0"]]);
  assert.deepEqual([text(result.buckets.PLATFORM), text(result.buckets.UNREACHED), text(result.buckets.UNPARSED), featuresOf(result).F], ["13 1 0", "2 0 0", "0 0 0", ["1 0 0", "1 0 0", "0 0 0"]]);
  assert.deepEqual([result.features[0]?.reachedUnits, result.unreachedFiles.map((f) => f.unreachedUnits)], [3, [["c"]]]);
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
  const base = { mode: "EQUAL_REACH", featureIds: ["F"], visits: [visitOf("X", "a.ts#a")], platformRules: [] } as const;
  assert.throws(() => allocate({ ...base, files: [file("a.ts", { a: [1] }, [0])], declarations: [] }), isInternal);
  const declarations = [{ relativePath: "t.ts", name: "T", lines: lines([2]), usedBy: new Set<string>() }];
  assert.throws(() => allocate({ ...base, files: [file("t.ts", {}, [1])], declarations }), isInternal);
});
