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
import { collectDeclarationLines } from "../src/analysis/declarationLines.ts";
import { NameIndex } from "../src/analysis/names.ts";
import { codebaseOf } from "./helpers.ts";
import type { Files } from "./helpers.ts";

/** 宣言ごとの、code の行の数と使う単位。 */
function linesOf(files: Files): Record<string, [code: number, usedBy: string[]]> {
  const codebase = codebaseOf(files);
  const found = collectDeclarationLines(codebase, () => new NameIndex(codebase));
  return Object.fromEntries(found.map((d) => [`${d.relativePath} ${d.name}`, [d.lines.code, [...d.usedBy].sort()]]));
}

test("型と定数は、名前を書いた単位が使う。別の宣言を通した使い方もたどる", () => {
  const found = linesOf({
    "types.ts": `import type { X } from "x";
/** 状態 */
export type Status = "a" | "b";
export interface Order {
  status: Status;
}
export const LIMIT = 3, OTHER = 4;
export enum Kind { A }
export default { size: 1 };
type Unused = X;
`,
    "order.ts": `import type { Order as O } from "./types";
import settings from "./types";
import * as types from "./types";
export function show(order: O) { return settings.size; }
export function limit() { return types.LIMIT; }
export class Shop { kind = types.Kind.A; open() {} }
`,
  });
  assert.deepEqual(found, {
    "types.ts Status": [1, ["order.ts#show"]],
    "types.ts Order": [3, ["order.ts#show"]],
    "types.ts LIMIT、OTHER": [1, ["order.ts#limit"]],
    "types.ts Kind": [1, ["order.ts#Shop.open"]],
    "types.ts default": [1, ["order.ts#show"]],
    "types.ts Unused": [1, []],
  });
});

test("起動の処理のように、機能の決まらないところも使う宣言は、使う単位を決めない", () => {
  const found = linesOf({
    "config.ts": "export const SHARED = 1;\nexport const OWN = 2;\nexport const ALL = 3;\n",
    "a.ts": 'import { SHARED, OWN } from "./config";\nexport function a() { return SHARED + OWN; }\n',
    "main.ts": 'import { SHARED } from "./config";\nconsole.log(SHARED);\n',
  });
  assert.deepEqual(found, { "config.ts SHARED": [1, []], "config.ts OWN": [1, ["a.ts#a"]], "config.ts ALL": [1, []] });
});

test("モジュールの全体を渡せば、中のすべての宣言を使う", () => {
  const found = linesOf({
    "config.ts": "export const A = 1;\nexport const B = 2;\n",
    "a.ts": 'import * as config from "./config";\nexport function a() { return Object.keys(config); }\n',
  });
  assert.deepEqual(found, { "config.ts A": [1, ["a.ts#a"]], "config.ts B": [1, ["a.ts#a"]] });
});

test("文言の辞書は 1 件ごとに、鍵の文字列を書いた単位が使う", () => {
  const found = linesOf({
    "ja.ts": `export const ja = {
  orders: {
    title: "受注",
    "note": "説明" +
      "の続き",
    count_one: "{{count}} 件",
    count_other: "{{count}} 件",
    size: 3,
  },
  status: { open: "受付", closed: \`終了\` },
  common: { ok: "OK" },
} as const;
`,
    "texts.ts": 'import { ja } from "./ja";\nexport const resources = { ja };\n',
    "page.tsx": `import { resources } from "./texts";
declare function t(key: string): string;
export function init() { return resources; }
export function Title() { return t("orders.title") + t("orders.count"); }
export function Status(s: string) { return t(\`status.\${s}\`); }
export function Note() { return <p title="orders.note">orders.title</p>; }
`,
  });
  assert.deepEqual(found, {
    "ja.ts ja.orders.title": [1, ["page.tsx#Title"]],
    "ja.ts ja.orders.note": [2, ["page.tsx#Note"]],
    "ja.ts ja.orders.count_one": [1, ["page.tsx#Title"]],
    "ja.ts ja.orders.count_other": [1, ["page.tsx#Title"]],
    "ja.ts ja.status.open": [1, ["page.tsx#Status"]],
    "ja.ts ja.status.closed": [0, ["page.tsx#Status"]],
    // 鍵の見つからない文言は、辞書の変数を使う単位のものとする。
    "ja.ts ja.common.ok": [1, ["page.tsx#init"]],
    "texts.ts resources": [1, ["page.tsx#init"]],
  });
});

test("鍵で使っていないオブジェクトは、1 つの宣言として扱う", () => {
  const found = linesOf({
    "names.ts": 'export const NAMES = {\n  a: "甲",\n  b: "乙",\n};\n',
    "a.ts": 'import { NAMES } from "./names";\nexport function a() { return NAMES.a; }\n',
  });
  assert.deepEqual(found, { "names.ts NAMES": [4, ["a.ts#a"]] });
});
