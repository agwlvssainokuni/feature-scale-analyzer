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
import path from "node:path";
import { Exclude } from "../src/project/glob.ts";
import { isTarget, scanProject } from "../src/project/scan.ts";
import { Codebase } from "../src/source/codebase.ts";
import { compiler, problemsOf, projectWith } from "./helpers.ts";

const scan = (root: string, ...excludes: string[]) => scanProject(compiler(), root, excludes.map((text) => new Exclude(text, "OPTION")));
const json = (value: unknown) => JSON.stringify(value);
const names = (files: readonly { relativePath: string }[]) => files.map((f) => f.relativePath);

test("型の宣言・テスト・外部の依存を除く .ts と .tsx を対象にする", () => {
  for (const file of ["a.ts", "src/A.tsx", "src/test.ts", "src/spec/a.ts", "a.d.tsx"]) assert.ok(isTarget(file), file);
  for (const file of ["a.js", "a.mts", "a.d.ts", "a.test.ts", "src/a.spec.tsx", "src/__tests__/a.ts", "node_modules/x/a.ts"]) assert.ok(!isTarget(file), file);
});

test("tsconfig.json が含む対象を相対パスの順に並べ、除外したものも型の解決には残す", () => {
  const root = projectWith({ "src/b.ts": "", "src/B.ts2": "", "src/a.ts": "", "src/a.test.ts": "", "src/env.d.ts": "", "gen/x.ts": "", "gen/y.ts": "" });
  const found = scan(root, "gen/**", "none/*");
  assert.deepEqual(names(found.targets), ["src/a.ts", "src/b.ts"]);
  assert.deepEqual(names(found.excluded), ["gen/x.ts", "gen/y.ts"]);
  assert.deepEqual(found.globUses.map((u) => u.matchedFiles), [2, 0]);
  assert.ok(found.programFiles.includes(path.join(root, "src/env.d.ts")));
  assert.ok(found.programFiles.includes(path.join(root, "gen/x.ts")));
  assert.deepEqual(found.followedConfigs, []);
});

test("対象のファイルのない tsconfig.json は、references を入れ子までたどる", () => {
  const root = projectWith({
    "tsconfig.json": json({ files: [], references: [{ path: "./tsconfig.node.json" }, { path: "./app" }] }),
    "tsconfig.node.json": json({ files: ["vite.config.ts"], references: [{ path: "./app" }] }),
    "app/tsconfig.json": json({ include: ["src"], compilerOptions: { jsx: "preserve", paths: { "@/*": ["./src/*"] } }, references: [{ path: ".." }] }),
    "vite.config.ts": "",
    "app/src/a.ts": "",
    "app/src/b.ts": "",
  });
  const found = scan(root);
  assert.deepEqual(names(found.targets), ["app/src/a.ts", "app/src/b.ts", "vite.config.ts"]);
  // 対象の最も多い設定が先頭になり、コンパイラの設定に使われる。
  assert.deepEqual(found.followedConfigs, [
    { relativePath: "app/tsconfig.json", targetCount: 2 },
    { relativePath: "tsconfig.node.json", targetCount: 1 },
  ]);
  assert.deepEqual(found.options.paths, { "@/*": [path.join(root, "app/src/*")] });
  assert.deepEqual(found.warnings, []);
});

test("ほかの設定からは paths だけを足し、行き先が違えば警告する", () => {
  const root = projectWith({
    "tsconfig.json": json({ files: [], references: [{ path: "./a" }, { path: "./b" }] }),
    "a/tsconfig.json": json({ compilerOptions: { paths: { "@/*": ["./*"] } }, files: ["1.ts", "2.ts"] }),
    "b/tsconfig.json": json({ compilerOptions: { paths: { "@/*": ["./*"], "b/*": ["./*"] } }, files: ["1.ts"] }),
    "a/1.ts": "",
    "a/2.ts": "",
    "b/1.ts": "",
  });
  const { options, warnings } = scan(root);
  assert.deepEqual(options.paths, { "@/*": [path.join(root, "a/*")], "b/*": [path.join(root, "b/*")] });
  assert.equal(warnings.length, 1);
  assert.match(warnings[0]!, /^paths の @\/\* の行き先が a\/tsconfig\.json と b\/tsconfig\.json で違います/);
});

test("baseUrl を使う取り込みも解決できる", () => {
  const root = projectWith({
    "tsconfig.json": json({ compilerOptions: { baseUrl: "./src", module: "esnext", moduleResolution: "bundler", types: [], paths: { "~/*": ["lib/*"] } }, include: ["src"] }),
    "src/lib/util.ts": "export function util() {}\n",
    "src/main.ts": 'import { util } from "lib/util";\nimport { util as same } from "~/util";\nutil; same;\n',
  });
  const codebase = new Codebase(compiler(), scan(root));
  const main = codebase.parsed.find((f) => f.relativePath === "src/main.ts")!;
  for (const statement of main.sourceFile.statements.slice(2)) {
    const name = (statement as unknown as { expression: Parameters<Codebase["declarationsAt"]>[0] }).expression;
    assert.deepEqual(codebase.declarationsAt(name).map((d) => codebase.unitOf(d)?.signature), ["src/lib/util.ts#util"]);
  }
});

test("対象を決められなければ入力の誤り", () => {
  const reasons = (root: string, ...excludes: string[]) => problemsOf(() => scan(root, ...excludes)).map((p) => p.reason);
  assert.match(reasons("/no/such/directory")[0]!, /対象ルートがないか/);
  assert.match(reasons(path.join(projectWith({ "a/x": "" }), "a"))[0]!, /直下に tsconfig\.json がありません/);
  assert.match(reasons(projectWith({ "a.js": "" }))[0]!, /1 つもありません/);
  assert.match(reasons(projectWith({ "a.ts": "", "b.ts": "" }), "*.ts")[0]!, /すべての対象のファイル（2 件）/);
  assert.match(reasons(projectWith({ "tsconfig.json": "{ files: [", "a.ts": "" }))[0]!, /^tsconfig\.json を読めません/);
  // 参照先の誤りは、まとめて知らせる。
  const root = projectWith({ "tsconfig.json": json({ files: [], references: [{ path: "./x" }, { path: "./y" }] }), "y/tsconfig.json": "{,}" });
  const found = problemsOf(() => scan(root));
  assert.deepEqual([...new Set(found.map((p) => p.file))], ["x/tsconfig.json", "y/tsconfig.json"]);
});
