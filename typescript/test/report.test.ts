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
import { EXIT_INPUT_ERROR, EXIT_OK } from "../src/cli.ts";
import { INTERMEDIATE } from "../src/measurement/save.ts";
import { projectWith, temporaryDirectory } from "./helpers.ts";
import { filesIn, run, section, shop } from "./runCli.ts";

const PLATFORM = path.join(import.meta.dirname, "../samples/shop/platform.yaml");

/** 仮の出力先に、保存した実行を写す。 */
function saved(files: Readonly<Record<string, string>>): string {
  const directory = path.join(temporaryDirectory(), "saved");
  for (const [name, content] of Object.entries(files)) {
    fs.mkdirSync(path.dirname(path.join(directory, name)), { recursive: true });
    fs.writeFileSync(path.join(directory, name), content);
  }
  return directory;
}

/** 起動のたびに変わる行と、元の実行を示すところを除く。 */
function comparable(files: Readonly<Record<string, string>>): Record<string, string> {
  return Object.fromEntries(Object.entries(files).map(([name, text]) => [name, text.replace(/^- 元の実行：.*\n/m, "").replace(/("sourceRunId": )"[^"]*"/, "$1null")]));
}

const report = (runDir: string, ...more: string[]) => run(["report", "--run-dir", runDir, "--output-dir=fsa-out", ...more]);
const source = run(shop());

describe("按分と出力のやり直し", () => {
  test("何も指定しなければ、同じ結果になる", () => {
    const { code, stdout, stderr, results } = report(saved(source.results!));
    assert.deepEqual([code, stderr], [EXIT_OK, ""]);
    assert.match(stdout, /^元の実行を読みました（20261205T100000Z-01020304、ファイル 12 件、単位 16 件、機能 2 件）\n按分と出力が終わりました（総量の整合 OK）\n要約：/);
    assert.deepEqual(comparable(results!), source.results);
    assert.match(results!["report.md"]!, /^- 元の実行：20261205T100000Z-01020304（/m);
  });

  test("按分方式・基盤・形式を変えた結果は、同じ指定の analyze と一致し、さらにやり直せる", () => {
    const change = ["--allocation=CALL_COUNT", "--platform", PLATFORM, "--format=json,md"];
    const changed = report(saved(source.results!), ...change);
    assert.deepEqual(comparable(changed.results!), run(shop(...change)).results);

    const none = path.join(temporaryDirectory(), "none.yaml");
    fs.writeFileSync(none, "rules: []\n");
    const again = report(saved(changed.results!), "--allocation=EQUAL_REACH", "--platform", none, "--format=jsonl,csv,md");
    assert.deepEqual(comparable(again.results!), source.results);
  });

  test("起点・ルート・除外・設定・解析不可の知らせも引き継ぐ", () => {
    const root = projectWith({
      "tsconfig.json": '{ "files": [], "references": [{ "path": "app" }] }',
      "app/tsconfig.json": '{ "include": ["."] }',
      "app/a.ts": "export function a(f?: () => void) { f?.(); }\n",
      "app/bad.ts": "export function (\n",
      "app/skip.ts": "export {};\n",
    });
    const definition = path.join(temporaryDirectory(), "e.yaml");
    fs.writeFileSync(definition, "features:\n  - featureId: F\n    entrypoints:\n      - unit: app/a.ts#a\n      - route: /none\nignoredRoutes: [/gone]\n");
    const analyzed = run(["analyze", `--project-root=${root}`, `--entrypoints=${definition}`, "--exclude=app/skip.ts"]);
    const text = analyzed.results!["report.md"]!;
    assert.match(section(text, "解析できなかったファイル"), /app\/bad\.ts/);
    assert.match(section(text, "起点が見つからなかった機能"), /\/none/);
    assert.match(section(text, "6. 算出方法"), /app\/tsconfig\.json[^]*app\/skip\.ts/);
    assert.deepEqual(comparable(report(saved(analyzed.results!)).results!), analyzed.results);
  });

  test("出力先の既定は元の実行の隣で、元の実行は変えない", () => {
    const directory = saved(source.results!);
    assert.equal(run(["report", "--run-dir", directory]).code, EXIT_OK);
    const [made, ...others] = fs.readdirSync(path.dirname(directory)).filter((name) => name !== "saved");
    assert.deepEqual([made, others], ["20261205T100000Z-01020304", []]);
    assert.deepEqual(Object.fromEntries(filesIn(directory).map((name) => [name, fs.readFileSync(path.join(directory, name), "utf8")])), source.results);
  });
});

describe("中間データの確かめ", () => {
  /** 1 つのファイルの中の、最初に当たるところだけを書き換える。 */
  const broken = (name: string, from: string | RegExp, to: string) => {
    const text = source.results![name]!;
    assert.notEqual(text.replace(from, to), text, name);
    return saved({ ...source.results, [name]: text.replace(from, to) });
  };
  const firstLine = /^.*\n/;
  const repeated = "$&$&";

  test("壊れた中間データは、場所を示して入力の誤りにし、何も書かない", () => {
    const { run: header, files, units, declarations, reach, unresolved } = INTERMEDIATE;
    const cases: [name: string, from: string | RegExp, to: string, expected: RegExp][] = [
      [header, '"schemaVersion": "1.0"', '"schemaVersion": "9"', /形の版が 1\.0 ではありません[^]*項目：schemaVersion/],
      [header, "{", "", /JSON として読めません/],
      [header, '"ORDERS"', '"CUSTOMERS"', /機能が重なっています：CUSTOMERS/],
      [header, '"platformRules": []', '"platformRules": [{ "ruleId": "a", "kind": "file", "pattern": "/a" }]', /\/ で始まっています[^]*項目：platformRules\[0\]\.pattern/],
      [header, '"excludes": []', '"excludes": [{ "pattern": "a//b", "origin": "OPTION", "matchedFiles": 0 }]', /空の段があります/],
      [files, '"code":', '"code":1', /行の数の合計が、ファイルの行の数と合いません[^]*行：1\n/],
      [files, '"code":', '"code":-', /以下の整数ではありません[^]*項目：totals\.code/],
      [files, firstLine, repeated, /ファイルが重なっています/],
      [files, firstLine, "", /files\.jsonl にありません[^]*saved[/\\]intermediate[/\\]units\.jsonl\n {2}行：1\n/],
      [files, /"runId":"[^"]*"/, '"runId":"other"', /実行 ID が intermediate\/run\.json と違います/],
      [units, firstLine, repeated, /単位が重なっています/],
      [units, /"signature":"[^#]*#/, '"signature":"other.ts#', /<相対パス>#<名前> の形ではありません/],
      [declarations, '"code":', '"code":9', /宣言の行の数の合計が、ファイルの行の数を超えています/],
      [declarations, /"usedBy":\[[^\]]*\]/, '"usedBy":["x.ts#x"]', /中間データにない単位です：x\.ts#x/],
      [reach, firstLine, repeated, /到達が重なっています/],
      [reach, /"featureId":"[^"]*"/, '"featureId":"X"', /中間データにない機能です：X/],
      [reach, /"isEntrypoint":false,"callCount":\d+/, '"isEntrypoint":false,"callCount":0', /起点でも、呼び出しで届いたのでもない単位です/],
      [unresolved, /"reason":"[^"]*"/, '"reason":"X"', /のどれかではありません[^]*項目：reason/],
    ];
    for (const [name, from, to, expected] of cases) {
      const { code, stdout, stderr, results } = report(broken(name, from, to));
      assert.deepEqual([code, stdout, results], [EXIT_INPUT_ERROR, "", undefined], `${name} ${to}`);
      assert.match(stderr, expected);
      assert.match(stderr, /ファイル：.*saved[/\\]intermediate[/\\]/);
    }
  });

  test("実行のディレクトリでなければ、基盤の定義の誤りと合わせて示す", () => {
    const { code, stderr, results } = report("none", "--platform=none.yaml");
    assert.deepEqual([code, results], [EXIT_INPUT_ERROR, undefined]);
    assert.match(stderr, /実行の中間データを読めません（ENOENT）[^]*none[/\\]intermediate[/\\]run\.json[^]*基盤コード定義を読めません（ENOENT）/);
  });
});
