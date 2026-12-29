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
import { codebaseOf } from "./helpers.ts";

const measure = (text: string | Uint8Array, name = "a.tsx") => codebaseOf({ [name]: text }).files[0]!;
const MARKS = { code: "#", comment: "/", blank: "." };
const kindsOf = (text: string) => codebaseOf({ "a.tsx": text }).parsed[0]!.table.kinds.map((kind) => MARKS[kind]).join("");
const unitNames = (text: string) => measure(text).units.map((u) => u.name);

describe("行の分類", () => {
  test("コメントの外に文字のある行が code になる", () => {
    assert.equal(kindsOf("// a\n\nfoo(); // b\n/* c */ bar();\n/** d\n\n */\n  \t\n"), "/.##/./.");
  });

  test("文字列・テンプレート・正規表現・JSX のテキストの中の記号はコメントではない", () => {
    const text = ['const a = "// x";', "const b = `", "// y", "/* z", "`;", "const c = /\\/*/;", "const d = <p>", "  // text", "  /* text */", "</p>;"].join("\n");
    const { totals } = measure(text);
    assert.deepEqual(totals, { code: 10, comment: 0, blank: 0 });
  });

  test("コードと同じ行から始まる、複数の行のコメント", () => {
    const text = ["foo(); /* a", "  b", "  c */", "const d = <p>", "  {/* e", "     f", "     g */}", "</p>;"].join("\n");
    assert.deepEqual(measure(text).totals, { code: 5, comment: 3, blank: 0 });
  });

  test("行は LF・CRLF・CR で区切り、最後の改行の後は数えない", () => {
    assert.deepEqual(measure("a;\r\n\r// b\rc;\n").totals, { code: 2, comment: 1, blank: 1 });
    assert.deepEqual(measure("").totals, { code: 0, comment: 0, blank: 0 });
    assert.deepEqual(measure("a;\n ").totals, { code: 1, comment: 0, blank: 1 });
  });

  test("BOM を読み飛ばし、読めないバイトは置き換えて数える", () => {
    assert.deepEqual(measure("\ufeff// a\n\ufeff").totals, { code: 0, comment: 1, blank: 1 });
    assert.deepEqual(measure(new Uint8Array([0x2f, 0x2f, 0xff, 0x0a, 0x61, 0x3b])).totals, { code: 1, comment: 1, blank: 0 });
  });
});

describe("単位", () => {
  test("最上位の関数と、関数を入れた変数", () => {
    const text = `
function load() {}
export const save = () => {}, limit = 3, remove = function () {};
let wrapped = ((() => {}) as () => void);
const { a } = { a() {} };
{ function inner() {} }
if (limit) { const no = () => {}; }
declare function declared(): void;
`;
    assert.deepEqual(unitNames(text), ["load", "remove", "save", "wrapped"]);
  });

  test("react の memo・forwardRef で包んだ関数。ほかの包みは単位にしない", () => {
    const text = `
import React, { memo, forwardRef as fr } from "react";
import * as R from "react";
import { memo as other } from "other";
const A = memo(() => null);
const B = memo(fr(function b() { return null; }));
const C = React.memo(() => null);
const D = R.forwardRef(() => null);
const E = other(() => null);
const F = React.lazy(() => null);
`;
    assert.deepEqual(unitNames(text), ["A", "B", "C", "D"]);
  });

  test("既定のエクスポート", () => {
    assert.deepEqual(unitNames("export default () => {};"), ["default"]);
    assert.deepEqual(unitNames("export default function () {}"), ["default"]);
    assert.deepEqual(unitNames("export default function Page() {}"), ["Page"]);
    assert.deepEqual(unitNames('import { memo } from "react";\nexport default memo(function Page() { return null; });'), ["Page"]);
    // 関数の式の名前が最上位の関数と重なってもよい。
    assert.deepEqual(unitNames('import { memo } from "react";\nfunction Page() {}\nexport default memo(function Page() { return null; });'), ["Page", "default"]);
    assert.deepEqual(unitNames("const x = 1;\nexport default x;"), []);
  });

  test("クラスのメンバー", () => {
    const text = `
abstract class Cart {
  items = [];
  handler = () => {};
  constructor() {}
  add() {}
  static make() {}
  get total() { return 1; }
  set total(v) {}
  static get size() { return 1; }
  #secret() {}
  "a b"() {}
  [Symbol.iterator]() {}
  abstract save(): void;
}
export default class { run() {} }
`;
    assert.deepEqual(unitNames(text), [
      "Cart.#secret",
      "Cart.[Symbol.iterator]",
      "Cart.a_b",
      "Cart.add",
      "Cart.constructor",
      "Cart.get:total",
      "Cart.set:total",
      "Cart.static:get:size",
      "Cart.static:make",
      "default.run",
    ]);
  });

  test("オーバーロードのシグネチャは、実装とまとめる", () => {
    const text = `function f(a: string): void;
function f(a: number): void;

function f(a: unknown) {}
class C {
  m(a: string): void;
  m(a: unknown) {}
}
`;
    const { units, outside } = measure(text);
    assert.deepEqual(units.map((u) => [u.name, u.lines]), [
      ["C.m", { code: 2, comment: 0, blank: 0 }],
      ["f", { code: 3, comment: 0, blank: 1 }],
    ]);
    assert.deepEqual(outside, { code: 2, comment: 0, blank: 0 });
  });

  test("構文の誤りか、同じ名前の関数があるファイルは解析不可とし、すべての行を単位の外に数える", () => {
    for (const text of ["function f( {\n// a\n", "function f() {}\nfunction f() {}\n"]) {
      const { units, totals, outside, failure } = measure(text);
      assert.deepEqual(units, []);
      assert.deepEqual(outside, totals);
      assert.ok(failure);
    }
  });
});

describe("行の帰属", () => {
  test("単位の前のコメントと空行は単位に、ファイルの末尾のものは未帰属になる", () => {
    const { units, outside, unattributed } = measure(`// 取り込みの説明
import "x";

/** f の説明 */
function f() {
  // 中
}

const LIMIT = 3;
function g() {}
// 末尾

`);
    assert.deepEqual(units.map((u) => u.lines), [
      { code: 2, comment: 2, blank: 1 },
      { code: 1, comment: 0, blank: 0 },
    ]);
    assert.deepEqual(outside, { code: 2, comment: 1, blank: 1 });
    assert.deepEqual(unattributed, { code: 0, comment: 1, blank: 1 });
  });

  test("1 行に複数の単位があれば、先に始まる単位の行になる", () => {
    const { units } = measure("function a() {} function b() {\n}\nconst c = () => {}, d = () => {};\n");
    assert.deepEqual(units.map((u) => [u.name, u.lines.code]), [["a", 1], ["b", 1], ["c", 1], ["d", 0]]);
  });
});
