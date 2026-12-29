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
import os from "node:os";
import path from "node:path";
import { loadDefinition, parseDefinition } from "../src/definition/definition.ts";
import { problemsOf } from "./helpers.ts";

const parse = (text: string) => parseDefinition(text, "fsa.yaml");
const problems = (text: string) => problemsOf(() => parse(text));
const reasons = (text: string) => problems(text).map((p) => `${p.line ?? "-"}: ${p.reason}`);
const feature = (entrypoints: string) => `features:\n  - featureId: A\n    entrypoints:\n${entrypoints}`;

describe("定義の読み取り", () => {
  test("ルートと関数の起点、除外、割り当てないルートを読む", () => {
    const definition = parse(`
schemaVersion: "1.0"
features:
  - featureId: ORDER
    description: 受注
    entrypoints:
      - route: /orders
      - unit: src/orders/export.ts#exportCsv
ignoredRoutes: ["*", /admin]
excludes:
  - "**/generated/**"
`);
    const [order] = definition.features;
    assert.equal(order?.description, "受注");
    assert.deepEqual(
      order?.entrypoints.map((e) => [e.kind, e.text, e.line]),
      [
        ["route", "/orders", 7],
        ["unit", "src/orders/export.ts#exportCsv", 8],
      ],
    );
    assert.deepEqual(definition.ignoredRoutes, ["*", "/admin"]);
    assert.deepEqual(definition.excludes.map((g) => [g.text, g.origin]), [["**/generated/**", "DEFINITION"]]);
  });

  test("Java の起点は読み飛ばし、それだけの機能は起点のない機能になる", () => {
    const definition = parse(`
features:
  - featureId: A
    entrypoints: [{ method: "app.A#run" }, { route: /a }]
  - featureId: B
    entrypoints: [{ method: "app.B#run(int, java.lang.String)" }]
`);
    assert.deepEqual(definition.features.map((f) => f.entrypoints.map((e) => e.text)), [["/a"], []]);
  });

  test("自分の使う起点が 1 つもなければ、定義の取り違えとみなす", () => {
    assert.match(problems(feature("      - method: app.A#run"))[0]!.reason, /route と unit の起点が 1 つもありません/);
    // 起点の書き方に誤りがあるときは、その誤りだけを知らせる。
    assert.deepEqual(reasons(feature("      - route: 3")), ["4: route が空でない文字列ではありません"]);
  });

  test("版は 1 系だけ。文字列でも数でもよい", () => {
    for (const version of ["1", "1.0", "1.10", '"1"', '"1.2"']) parse(`schemaVersion: ${version}\n${feature("      - route: /a")}`);
    for (const version of ["2", '"2.0"', "1.x", "[1]", "true"]) {
      assert.deepEqual(reasons(`schemaVersion: ${version}\n${feature("      - route: /a")}`), ["1: schemaVersion が 1 系の版（1・1.0 など）ではありません"]);
    }
  });

  test("JSON の定義も、行つきで読む", () => {
    const text = '{\n\t"features": [\n\t\t{ "featureId": "A", "entrypoints": [{ "route": "\\/a" }] }\n\t]\n}';
    assert.deepEqual(parseDefinition(text, "fsa.json", "JSON").features[0]?.entrypoints.map((e) => [e.text, e.line]), [["/a", 3]]);
    assert.match(problemsOf(() => parseDefinition("features: []", "fsa.json", "JSON"))[0]!.reason, /JSON として読めません/);
    assert.deepEqual(problemsOf(() => parseDefinition('{"features": [],\n"features": []}', "fsa.json", "JSON")).map((p) => [p.line, p.reason]), [[2, "同じキーが重なっています"]]);
  });
});

describe("定義の誤り", () => {
  test("元の形式の書き方には、新しい書き方を示す", () => {
    const found = problems(`
features:
  - featureId: A
    routes:
      - path: /a
    units: [src/a.ts#a]
  - featureId: B
    entrypoints:
      - path: /b
ignoredRoutes:
  - path: "*"
`);
    const fixFor = (item: string) => found.find((p) => p.item === item)?.fix ?? "";
    assert.match(fixFor("features[0].routes"), /- route: \/orders/);
    assert.match(fixFor("features[0].units"), /- unit: /);
    assert.match(fixFor("features[1].entrypoints[0].path"), /- route: \/orders/);
    assert.match(fixFor("ignoredRoutes[0]"), /- \/admin/);
  });

  test("起点は 1 件に 1 つだけ書く", () => {
    const text = feature("      - {}\n      - { route: /a, unit: src/a.ts#a }\n      - /a\n      - route: /b\n      - route: /b");
    assert.deepEqual(reasons(text), [
      "4: 起点に route・unit・method のどれか 1 つだけを書いていません",
      "5: 起点に route・unit・method のどれか 1 つだけを書いていません",
      "6: 起点が対応表（マップ）ではありません",
      "8: 起点 route: /b が同じ機能の中で重なっています",
    ]);
  });

  test("unit の形を確かめる", () => {
    assert.deepEqual(reasons(feature("      - unit: src/a.ts\n      - unit: src/a b.ts#a\n      - unit: a#b#c")), [
      "4: unit の値 src/a.ts が<相対パス>#<名前> の形ではありません",
      "5: unit の値 src/a b.ts#a が空白を含んでいます",
      "6: unit の値 a#b#c が<相対パス>#<名前> の形ではありません",
    ]);
  });

  test("機能の ID と必須の項目を確かめ、誤りをまとめて行の順に出す", () => {
    const text = `
features:
  - featureId: A
    entrypoints: [{ route: /a }]
    owner: x
  - featureId: A
    entrypoints: []
  - featureId: "a b"
    description: 3
  - entrypoints: [{ route: /b }]
excludes: ["/a", a, a]
`;
    assert.deepEqual(reasons(text), [
      "5: 知らないキー owner があります",
      "6: featureId A が重なっています",
      "7: entrypoints が 1 件以上の並びではありません",
      "8: featureId の形が正しくありません",
      "8: 必須の項目 entrypoints がありません",
      "9: description が文字列ではありません",
      "10: 必須の項目 featureId がありません",
      "11: 除外のパターンが / で始まっています（対象ルートからの相対パスで書きます）：/a",
      "11: excludes の値 a が重なっています",
    ]);
  });

  test("最上位の形を確かめる", () => {
    for (const text of ["", "[]", "a"]) assert.match(problems(text)[0]!.reason, /最上位が対応表/);
    assert.deepEqual(problems("excludes: [a]").map((p) => p.reason), ["必須の項目 features がありません"]);
  });

  test("使い回しや型の指定、2 つめの文書は使えない", () => {
    const text = `features:
  - &a
    featureId: A
    entrypoints: [{ route: *b }, { route: !!str a }]
  - <<: x
---
b: 1
`;
    const found = reasons(text).map((r) => r.split("（")[0]);
    assert.deepEqual(found, ["3: アンカー", "4: 別名", "4: タグ", "5: マージキー", "7: 2 つめ以降の文書は使えません"]);
    assert.deepEqual(reasons("%TAG ! tag:example.com,2000:\n---\nfeatures: []"), ["1: %TAG の指示は使えません"]);
  });

  test("重なったキーと、深すぎる入れ子は誤り", () => {
    assert.deepEqual(reasons("features: []\nfeatures: []"), ["2: 同じキーが重なっています"]);
    const nested = (depth: number) => `features: ${"[".repeat(depth)}${"]".repeat(depth)}`;
    assert.doesNotMatch(reasons(nested(63))[0]!, /入れ子/);
    assert.deepEqual(reasons(nested(64)), ["1: 入れ子が 64 段を超えています"]);
    assert.deepEqual(reasons(nested(200_000)), ["1: 入れ子が 64 段を超えています"]);
  });
});

test("定義のファイルの拡張子・文字コード・大きさを確かめる", (t) => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "fsa-definition-"));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  const load = (name: string, content?: string | Uint8Array) => {
    if (content !== undefined) fs.writeFileSync(path.join(dir, name), content);
    return loadDefinition(path.join(dir, name), name);
  };
  const reason = (name: string, content?: string | Uint8Array) => problemsOf(() => load(name, content))[0]!.reason;
  assert.equal(load("bom.yml", `\ufeff${feature("      - route: /a")}`).features.length, 1);
  assert.match(reason("fsa.txt", "features: []"), /拡張子/);
  assert.match(reason("missing.yaml"), /読めません（ENOENT）/);
  assert.match(reason("sjis.yaml", new Uint8Array([0x61, 0x3a, 0x20, 0x82, 0xa0])), /UTF-8 ではありません/);
  assert.match(reason("big.yaml", "#".repeat(10 * 1024 * 1024 + 1)), /10 MB を超えています/);
});

describe("Java 版と共通の例", () => {
  const root = path.join(import.meta.dirname, "../../testdata/definitions");
  const examples = (directory: string) => fs.readdirSync(path.join(root, directory)).map((name) => path.join(root, directory, name));

  test("同じ例を受け付ける", () => {
    assert.notEqual(examples("accepted").length, 0);
    for (const file of examples("accepted")) assert.equal(loadDefinition(file, file).features[0]?.entrypoints[0]?.kind, "route", file);
  });

  test("同じ例を誤りにする", () => {
    assert.notEqual(examples("rejected").length, 0);
    for (const file of examples("rejected")) assert.notEqual(problemsOf(() => loadDefinition(file, file)).length, 0, file);
  });
});
