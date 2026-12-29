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
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { allocate } from "../src/allocation/allocate.ts";
import { EXIT_INPUT_ERROR, EXIT_INTERNAL_ERROR, EXIT_OK, EXIT_UNBALANCED, main } from "../src/cli.ts";
import { Fraction } from "../src/core/fraction.ts";
import type { Environment } from "../src/environment.ts";
import { REACT_TYPES, projectWith, temporaryDirectory } from "./helpers.ts";
import type { Files } from "./helpers.ts";

const SHOP = path.join(import.meta.dirname, "..", "samples", "shop");

interface Run {
  code: number;
  stdout: string;
  stderr: string;
  /** 結果のファイルの名前から中身へ。実行のディレクトリを作っていなければ undefined。 */
  results: Record<string, string> | undefined;
  directory: string | undefined;
}

/** 仮の出力先で fsa を動かす。 */
function run(args: readonly string[], change: Partial<Environment> = {}): Run {
  const cwd = temporaryDirectory();
  let stdout = "";
  let stderr = "";
  const code = main(args, {
    stdout: (text) => (stdout += text),
    stderr: (text) => (stderr += text),
    cwd,
    now: () => new Date("2026-12-05T10:00:00Z"),
    randomBytes: () => new Uint8Array([1, 2, 3, 4]),
    allocate,
    ...change,
  });
  const output = path.join(cwd, "fsa-out");
  const [name] = fs.existsSync(output) ? fs.readdirSync(output) : [];
  if (name === undefined) return { code, stdout, stderr, results: undefined, directory: undefined };
  const directory = path.join(output, name);
  const results = Object.fromEntries(filesIn(directory).map((file) => [file, fs.readFileSync(path.join(directory, file), "utf8")]));
  return { code, stdout, stderr, results, directory };
}

function filesIn(directory: string): string[] {
  return fs
    .readdirSync(directory)
    .flatMap((name) => (fs.statSync(path.join(directory, name)).isDirectory() ? filesIn(path.join(directory, name)).map((inner) => `${name}/${inner}`) : [name]))
    .sort();
}

const shop = (...more: string[]) => ["analyze", "--project-root", SHOP, "--entrypoints", path.join(SHOP, "entrypoints.yaml"), ...more];

/** 仮のプロジェクトと定義で動かす。 */
function runWith(files: Files, definition: string, ...more: string[]): Run {
  const root = projectWith(files);
  const entrypoints = path.join(temporaryDirectory(), "fsa.yaml");
  fs.writeFileSync(entrypoints, definition);
  return run(["analyze", `--project-root=${root}`, `--entrypoints=${entrypoints}`, ...more]);
}

const definitionOf = (...entrypoints: string[]) => `features:\n  - featureId: F\n    entrypoints:\n${entrypoints.map((e) => `      - ${e}\n`).join("")}`;

/** レポートの、見出しの下の部分。 */
function section(report: string, title: string): string {
  const from = report.indexOf(` ${title}\n`);
  assert.ok(from >= 0, `見出しがありません：${title}`);
  const rest = report.slice(from + title.length + 2);
  const end = rest.search(/^#{2,3} /m);
  return end < 0 ? rest : rest.slice(0, end);
}

describe("付属のアプリの計測", () => {
  const { code, stdout, stderr, results, directory } = run(shop());
  const report = results?.["report.md"] ?? "";

  test("進み具合と要約を標準出力に書き、終了コード 0 で終わる", () => {
    assert.deepEqual([code, stderr], [EXIT_OK, ""]);
    assert.equal(
      stdout,
      `規模計測が終わりました（ファイル 12 件、単位 16 件）
到達解析が終わりました（機能 2 件、呼び出し箇所 18 件）
按分と出力が終わりました（総量の整合 OK）
要約：総量の整合 OK、未解決の呼び出し 2 件、解析不可のファイル 0 件、出力先 ${directory}
`,
    );
    const tables = ["buckets", "features", "shares"].flatMap((name) => [`result/${name}.csv`, `result/${name}.jsonl`]);
    assert.deepEqual(Object.keys(results!), [...["report.md", "result/reconciliation.json", "result/unresolved.json", ...tables]].sort());
  });

  test("明細の合計は、機能と枠の行の数と一致する", () => {
    const rows = (name: string) => results![`result/${name}.jsonl`]!.trimEnd().split("\n").map((line) => JSON.parse(line) as Record<string, any>);
    const sums = new Map<string, Fraction>();
    const fraction = (text: string) => Fraction.of(...(text.split("/").map(Number) as [number, number?]));
    for (const { featureId, bucket, code } of rows("shares")) sums.set(featureId ?? bucket, (sums.get(featureId ?? bucket) ?? Fraction.ZERO).plus(fraction(code)));
    for (const { featureId, bucket, code } of [...rows("features"), ...rows("buckets")]) assert.equal(`${sums.get(featureId ?? bucket) ?? 0}`, code);
  });

  test("選んだ形式だけを書く。整合と未解決の呼び出しは、いつも書く", () => {
    assert.deepEqual(Object.keys(run(shop("--format", "json, json")).results!), ["result/reconciliation.json", "result/result.json", "result/unresolved.json"]);
    assert.deepEqual(Object.keys(run(shop("--format=md")).results!), ["report.md", "result/reconciliation.json", "result/unresolved.json"]);
  });

  test("機能ごとの行の数を、正確な分数で書く", () => {
    const { status, grandTotals, sumOfTargets } = JSON.parse(results!["result/reconciliation.json"]!) as Record<string, any>;
    assert.deepEqual([status, grandTotals], ["OK", { code: 136, comment: 12, blank: 26 }]);
    assert.deepEqual(
      (sumOfTargets as any[]).map((t) => [t.featureId ?? t.bucket, t.code, t.comment, t.blank]),
      [
        ["CUSTOMERS", "323/8", "7/2", "29/4"],
        ["ORDERS", "429/8", "9/2", "41/4"],
        ["PLATFORM", "0", "0", "0"],
        ["UNREACHED", "81/4", "2", "7/2"],
        ["NO_UNIT", "87/4", "1", "5"],
        ["UNATTRIBUTED", "0", "1", "0"],
        ["UNPARSED", "0", "0", "0"],
      ],
    );
  });

  test("レポートに 6 つの章と、機能・未到達のファイル・未解決の呼び出しの表を書く", () => {
    assert.deepEqual(
      [...report.matchAll(/^## (.*)$/gm)].map((m) => m[1]),
      ["1. 総量の整合", "2. 機能別の規模", "3. 基盤の枠", "4. 未到達・単位なし・未帰属・解析不可の枠", "5. 要確認", "6. 算出方法"],
    );
    assert.match(section(report, "2. 機能別の規模"), /^\| ORDERS \| 受注の一覧と CSV の出力 \| 53\.63 \| 4\.50 \| 10\.25 \| 18\.00 \| 26\.13 \| 9\.50 \| 9 \|$/m);
    assert.match(section(report, "未到達のファイル"), /^\| src\/lib\/format\.ts \| 3\.50 \| 1\.00 \| 1\.00 \| 7 \| 2 件のうち 1 件：formatDate \|$/m);
    assert.match(section(report, "未解決の呼び出し"), /^\| src\/lib\/csv\.ts \| 7 \| src\/lib\/csv\.ts#toCsv \| column\(order\) \|$/m);
    assert.match(section(report, "どの機能にも割り当てていないルート"), /わざと外したルート（ignoredRoutes）：`\*`/);
    assert.match(section(report, "6. 算出方法"), /除外のパターン（定義の excludes と --exclude）：なし/);
  });

  test("按分方式を変えると、複数の機能が使う単位の分け方だけが変わる", () => {
    const { code, results: counted } = run(shop("--allocation", "CALL_COUNT"));
    assert.equal(code, EXIT_OK);
    const report = counted!["report.md"]!;
    assert.match(report, /^- 按分方式：CALL_COUNT$/m);
    assert.match(section(report, "6. 算出方法"), /按分の方式：CALL_COUNT。単位の行は、機能ごとの呼び出しの数/);
    const totals = (r: Record<string, string>) => (JSON.parse(r["result/reconciliation.json"]!) as { sumOfTargets: any[] }).sumOfTargets.map((t) => [t.featureId ?? t.bucket, t.code]);
    assert.notEqual(JSON.stringify(totals(counted!)), JSON.stringify(totals(results!)));
    assert.deepEqual(totals(counted!).slice(2), totals(results!).slice(2));
  });

  test("同じ入力なら、実行 ID と時刻を除いて同じ結果になる", () => {
    const again = run(shop(), { now: () => new Date("2027-01-01T00:00:00Z"), randomBytes: () => new Uint8Array(4) });
    const stable = (r: Record<string, string>) => Object.values(r).map((text) => text.replaceAll(/\d{8}T\d{6}Z-[0-9a-f]{8}|\d{4}-\d\d-\d\dT[\d:]+Z/g, "?"));
    assert.deepEqual(stable(again.results!), stable(results!));
  });
});

describe("警告", () => {
  const ROUTES = {
    "react-router.d.ts": 'declare module "react-router" { export function createBrowserRouter(routes: object[]): unknown }\ndeclare namespace JSX { interface IntrinsicElements { [name: string]: any } }\n',
    "a.tsx": `import { createBrowserRouter } from "react-router";
export function A() { return null; }
export function B() { return null; }
const make = () => () => null;
const Made = make();
createBrowserRouter([{ path: "/a", element: <A /> }, { path: "/b", element: <B /> }, { path: "/made", element: <Made /> }]);
`,
  };

  test("見つからない起点と、割り当てていないルートを知らせて続ける", () => {
    const { code, stderr, results } = runWith(ROUTES, `${definitionOf("route: /a", "route: /none", "route: /made", "unit: a.tsx#C")}ignoredRoutes: [/gone]\n`);
    assert.equal(code, EXIT_OK);
    assert.equal(
      stderr,
      `警告：機能 F の起点のパス /none に一致するルートがありません（ほかの起点の解析は続けます）。
警告：機能 F の起点のパス /made のルートの element が単位に当たりません（ほかの起点の解析は続けます）。
警告：機能 F の起点のシグネチャ a.tsx#C に一致する単位がありません（ほかの起点の解析は続けます）。
警告：ignoredRoutes のパス /gone に一致するルートがありません。
警告：ルート /b（a.tsx:6、B）をどの機能にも割り当てていません。
  この画面だけが使うコードは未到達に入ります。機能の entrypoints に route を足すか、わざと外すならエントリポイント定義の ignoredRoutes に書いてください。
`,
    );
    const report = results!["report.md"]!;
    assert.match(section(report, "起点が見つからなかった機能"), /^\| F \| \/none \| パスに一致するルートがありません \|$/m);
    assert.match(section(report, "どの機能にも割り当てていないルート"), /^\| \/b \| a\.tsx \| 6 \| B \|$/m);
    assert.match(section(report, "どの機能にも割り当てていないルート"), /`\/gone`（一致するルートがありません）/);
  });

  test("ルートの定義がなければ、割り当ては確かめていないと書く", () => {
    const { results, stderr } = runWith({ "a.ts": "export function a() {}\n" }, definitionOf("unit: a.ts#a"));
    assert.equal(stderr, "");
    assert.match(results!["report.md"]!, /ルートの定義を読み取れなかったので、割り当て漏れは確かめていません。/);
  });

  test("ほかのツールの起点だけの機能は、0 行の機能として載せる", () => {
    const { results, stderr } = runWith({ "a.ts": "export function a() {}\n" }, `${definitionOf("unit: a.ts#a")}  - featureId: SERVER\n    entrypoints:\n      - method: a.B#c\n`);
    assert.equal(stderr, "");
    assert.match(results!["report.md"]!, /^\| SERVER \|  \| 0\.00 \| 0\.00 \| 0\.00 \| 0\.00 \| 0\.00 \| 0\.00 \| 0 \|$/m);
  });

  test("構文の誤りのあるファイルは解析不可に入れて続ける", () => {
    const { code, stdout, results } = runWith({ "a.ts": "export function a() {}\n", "bad.ts": "function (\n// x\n" }, definitionOf("unit: a.ts#a"));
    assert.equal(code, EXIT_OK);
    assert.match(stdout, /解析不可のファイル 1 件/);
    assert.match(section(results!["report.md"]!, "解析できなかったファイル"), /^\| bad\.ts \| /m);
  });
});

describe("除外", () => {
  const FILES = { "a.ts": 'import { b } from "./gen/b";\nexport function a() { b(); }\n', "gen/b.ts": "export function b() {}\n", "c.ts": "export function c() {}\n" };

  test("定義と引数の glob を合わせて外し、当たった数を書く。当たらない glob は警告にする", () => {
    const { code, stdout, stderr, results } = runWith(FILES, `${definitionOf("unit: a.ts#a")}excludes: ["gen/**"]\n`, "--exclude", "c.ts", "--exclude=gen/**", "--exclude=none/**");
    assert.equal(code, EXIT_OK);
    assert.match(stdout, /^規模計測が終わりました（ファイル 1 件、単位 1 件、除外 2 件）$/m);
    assert.equal(stderr, "警告：除外のパターン none/** に当たるファイルがありません（綴りの誤りの疑いがあります。解析は続けます）。\n");
    const method = section(results!["report.md"]!, "6. 算出方法");
    assert.deepEqual(
      [...method.matchAll(/^ {2}- (.*?件)/gm)].map((m) => m[1]),
      ["`gen/**`（定義）：1 件", "`c.ts`（--exclude）：1 件", "`none/**`（--exclude）：0 件"],
    );
  });

  test("起点のファイルを除外していれば、何も書かずに入力の誤りにする", () => {
    const { code, stdout, stderr, results } = runWith(FILES, definitionOf("unit: gen/b.ts#b"), "--exclude=gen/**");
    assert.deepEqual([code, stdout, results], [EXIT_INPUT_ERROR, "", undefined]);
    assert.match(stderr, /機能 F の起点のシグネチャ gen\/b\.ts#b が、除外したファイル gen\/b\.ts にあります/);
    assert.match(stderr, /行：4\n/);
  });
});

test("references をたどったときは、読んだ設定をレポートに書く", () => {
  const { stdout, results } = runWith(
    { "tsconfig.json": '{ "files": [], "references": [{ "path": "./tsconfig.app.json" }] }', "tsconfig.app.json": '{ "include": ["src"] }', "src/a.ts": "export function a() {}\n" },
    definitionOf("unit: src/a.ts#a"),
  );
  assert.match(stdout, /ファイル 1 件/);
  assert.match(section(results!["report.md"]!, "6. 算出方法"), /`tsconfig\.app\.json` のものを使いました.*\n {2}- `tsconfig\.app\.json`：1 件/);
});

test("CSV の値に ' を付けたら、レポートに書く", () => {
  const { results } = runWith({ "+a.ts": "export function a() {}\n" }, definitionOf("unit: +a.ts#a"));
  assert.match(results!["result/shares.csv"]!, /,'\+a\.ts#a,'\+a\.ts,/);
  assert.match(section(results!["report.md"]!, "6. 算出方法"), /^- CSV の値：/m);
});

test("未解決の呼び出しは、理由ごとに 50 件までをレポートに載せ、全件を JSON に書く", () => {
  const calls = Array.from({ length: 53 }, (_, i) => `  x.f${i}();\n`).join("");
  const { results } = runWith({ "a.ts": `export function a(x: any) {\n${calls}}\n` }, definitionOf("unit: a.ts#a"));
  const shown = section(results!["report.md"]!, "未解決の呼び出し");
  assert.deepEqual([(shown.match(/^\| a\.ts /gm) ?? []).length, (JSON.parse(results!["result/unresolved.json"]!) as unknown[]).length], [50, 53]);
  assert.match(shown, /ほかに 3 件あります（全件は result\/unresolved\.json）。/);
});

describe("基盤の枠", () => {
  const platform = (name: string, text: string) => {
    const file = path.join(temporaryDirectory(), name);
    fs.writeFileSync(file, text);
    return `--platform=${file}`;
  };

  test("規則に当たるコードを、機能と未到達から分けて数える", () => {
    const rules = 'rules:\n  - id: layout\n    unit: src/components/Layout.tsx#Layout\n  - id: entry\n    file: src/main.tsx\n  - class: { suffix: Util }\n  - file: "gone/**"\n';
    const { code, stdout, stderr, results } = run(shop(platform("p.yaml", rules)));
    assert.equal(code, EXIT_OK);
    assert.match(stdout, /総量の整合 OK/);
    assert.equal(stderr, "警告：基盤コード定義の規則 rule-4（file: gone/**）に当たるファイルがありません（綴りの誤りの疑いがあります。解析は続けます）。\n");
    const rows = section(results!["report.md"]!, "3. 基盤の枠").split("\n").filter((line) => /^\| (layout|entry|rule-|合計)/.test(line));
    assert.deepEqual(rows.map((row) => row.split(" | ").slice(0, 4).join(" | ")), ["| layout | unit | src/components/Layout.tsx#Layout | 1", "| entry | file | src/main.tsx | 1", "| rule-4 | file | gone/** | 0", "| 合計 |  |  | "]);
    assert.doesNotMatch(section(results!["report.md"]!, "未到達のファイル"), /Layout\.tsx/);
  });

  test("エントリポイント定義と基盤コード定義の誤りは、合わせて示す", () => {
    const { code, stderr, results } = run(["analyze", "--project-root", SHOP, "--entrypoints=none.yaml", platform("p.yaml", "rules:\n  - file: /a\n")]);
    assert.deepEqual([code, results], [EXIT_INPUT_ERROR, undefined]);
    assert.match(stderr, /エントリポイント定義を読めません（ENOENT）[^]*file のパターンが \/ で始まっています[^]*行：2\n {2}項目：rules\[0\]\.file/);
  });
});

describe("エントリポイント定義のひな形", () => {
  const suggest = (root: string, output: string, ...more: string[]) => run(["suggest-entrypoints", `--project-root=${root}`, `--output=${output}`, ...more]);

  test("書いたひな形を、直さずに analyze に渡せる", () => {
    const file = path.join(temporaryDirectory(), "new.yaml");
    const { code, stdout, stderr } = suggest(SHOP, file, "--exclude", "none/**");
    assert.deepEqual([code, stderr], [EXIT_OK, "警告：除外のパターン none/** に当たるファイルがありません（綴りの誤りの疑いがあります。解析は続けます）。\n"]);
    assert.equal(stdout, `対象のファイルを読みました（ファイル 12 件、単位 16 件）\n候補は 3 件です（ルートのパスごとに 1 件）\nひな形を書きました：${file}\n`);
    const analyzed = run(["analyze", "--project-root", SHOP, "--entrypoints", file]);
    assert.deepEqual([analyzed.code, analyzed.stderr], [EXIT_OK, ""]);
  });

  test("既にあるファイルは上書きせず、書けない出力先とともに入力の誤りにする", () => {
    const directory = temporaryDirectory();
    const file = path.join(directory, "e.yaml");
    fs.writeFileSync(file, "手で直した定義");
    for (const [output, reason] of [[file, /同じ名前のファイルがあります/], [path.join(directory, "none/e.yaml"), /出力先のディレクトリがありません/]] as const) {
      const { code, stderr } = suggest(SHOP, output);
      assert.equal(code, EXIT_INPUT_ERROR);
      assert.match(stderr, reason);
    }
    assert.equal(fs.readFileSync(file, "utf8"), "手で直した定義");
  });

  test("候補にできないルートは警告し、候補がなくてもひな形を書く", () => {
    const file = path.join(temporaryDirectory(), "e.yaml");
    const source = `import { createBrowserRouter, Navigate } from "react-router";
const make = () => () => null;
const Made = make();
createBrowserRouter([{ path: "/made", element: <Made /> }, { path: "/old", element: <Navigate to="/made" /> }]);
`;
    const { code, stdout, stderr } = suggest(projectWith({ ...REACT_TYPES, "main.tsx": source }), file);
    assert.equal(code, EXIT_OK);
    assert.match(stdout, /候補がありませんでした/);
    assert.match(stderr, /^警告：ルート \/made（main\.tsx:\d+、Made）は、描く部品が単位に当たらないので候補にしていません。\n$/);
    assert.match(fs.readFileSync(file, "utf8"), /features: \[\]\n$/);
  });
});

describe("終了コード", () => {
  test("引数の誤りは 1 で、直し方を示す", () => {
    const required = ["--project-root", SHOP, "--entrypoints", "x.yaml"];
    const cases: [string[], RegExp][] = [
      [[], /サブコマンドがありません/],
      [["measure"], /知らないサブコマンドです：measure/],
      [["toString"], /知らないサブコマンドです：toString/],
      [["suggest-entrypoints", "--entrypoints=x"], /知らない引数です：--entrypoints=x/],
      [["analyze"], /必須の引数がありません：--project-root/],
      [["analyze", "--project-root", SHOP], /必須の引数がありません：--entrypoints/],
      [["analyze", ...required, "--verbose"], /知らない引数です：--verbose/],
      [["analyze", "--project-root", "--entrypoints", "x.yaml"], /引数に値がありません：--project-root/],
      [["analyze", ...required, "--output-dir="], /引数に値がありません：--output-dir/],
      [["analyze", ...required, "--project-root=x"], /同じ引数がくり返されています：--project-root/],
      [["analyze", ...required, "--exclude=", "--exclude=/a", "--exclude", "[a]"], /除外のパターンが空です[^]*で始まっています[^]*使えない文字/],
      [["analyze", ...required, "--format", "md,xml"], /知らない出力の形式です：xml/],
      [["analyze", ...required, "--allocation=equal"], /知らない按分方式です：equal[^]*EQUAL_REACH か CALL_COUNT/],
      [["analyze", ...required], /エントリポイント定義を読めません（ENOENT）/],
      [["analyze", "--project-root=none", "--entrypoints", path.join(SHOP, "entrypoints.yaml")], /対象ルートがないか、ディレクトリではありません/],
    ];
    for (const [args, expected] of cases) {
      const { code, stdout, stderr, results } = run(args);
      assert.deepEqual([code, stdout, results], [EXIT_INPUT_ERROR, "", undefined], args.join(" "));
      assert.match(stderr, expected);
      assert.match(stderr, /直し方：/);
    }
  });

  test("使い方は標準出力に書いて 0", () => {
    const cases: [string[], string][] = [
      [["--help"], "使い方：fsa <サブコマンド>"],
      [["analyze", "-h"], "使い方：fsa analyze --project-root <対象ルート> --entrypoints <定義> ["],
      [["analyze", "--project-root", SHOP, "--help"], "使い方：fsa analyze "],
      [["suggest-entrypoints", "--help"], "使い方：fsa suggest-entrypoints --project-root <対象ルート> [--output <ファイル>] [--exclude <glob>]..."],
    ];
    for (const [args, start] of cases) {
      const { code, stdout } = run(args);
      assert.deepEqual([code, stdout.slice(0, start.length)], [EXIT_OK, start]);
    }
  });

  test("総量が合わなければ、結果をすべて書いたうえで 2", () => {
    const { code, stdout, results } = run(shop(), {
      allocate: (input) => {
        const allocation = allocate(input);
        const { UNREACHED } = allocation.buckets;
        return { ...allocation, buckets: { ...allocation.buckets, UNREACHED: { ...UNREACHED, code: UNREACHED.code.minus(Fraction.of(1)) } } };
      },
    });
    assert.equal(code, EXIT_UNBALANCED);
    assert.match(stdout, /要約：総量の整合 NG（差 code 1、comment 0、blank 0）/);
    assert.match(section(results!["report.md"]!, "1. 総量の整合"), /総合の判定：NG/);
    assert.match(section(results!["report.md"]!, "行き先ごとの合計（正確な値）"), /^\| UNREACHED \| 77\/4 \| 2 \| 7\/2 \|$/m);
    assert.equal((JSON.parse(results!["result/reconciliation.json"]!) as { status: string }).status, "NG");
  });

  test("途中で失敗すれば 3 で、書きかけのディレクトリの場所を示す", () => {
    const { code, stderr, results, directory } = run(shop(), {
      allocate: () => {
        throw new Error("こわれた");
      },
    });
    assert.deepEqual([code, results], [EXIT_INTERNAL_ERROR, {}]);
    assert.equal(stderr, `内部エラー：Error: こわれた\n途中まで書いた実行のディレクトリを残しました：${directory}\n`);
  });
});

test("コマンドとして（シンボリックリンクからでも）起動でき、対象のプロジェクトには何も書かない", () => {
  const root = projectWith({ "a.ts": "export function a() {}\n" });
  const work = temporaryDirectory();
  fs.writeFileSync(path.join(work, "fsa.json"), JSON.stringify({ features: [{ featureId: "F", entrypoints: [{ unit: "a.ts#a" }] }] }));
  const cli = path.join(temporaryDirectory(), "fsa.ts");
  fs.symlinkSync(path.join(import.meta.dirname, "..", "src", "cli.ts"), cli);
  const { status, stdout } = spawnSync(process.execPath, [cli, "analyze", "--project-root", root, "--entrypoints", "fsa.json"], { cwd: work, encoding: "utf8" });
  assert.equal(status, EXIT_OK);
  assert.match(stdout, /総量の整合 OK/);
  assert.deepEqual([filesIn(root), fs.readdirSync(work).sort()], [["a.ts", "tsconfig.json"], ["fsa-out", "fsa.json"]]);
});
