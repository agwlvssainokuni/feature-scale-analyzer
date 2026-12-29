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
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { temporaryDirectory } from "./helpers.ts";

const ROOT = path.dirname(import.meta.dirname);
const SHOP = path.join(ROOT, "samples/shop");

function node(...args: string[]): string {
  const { status, stdout, stderr } = spawnSync(process.execPath, args, { encoding: "utf8" });
  assert.equal(status, 0, stderr);
  return stdout;
}

/** 見本を計測し、実行ごとに変わる 2 行を除いたレポートを返す。 */
function reportOf(program: string): string {
  const output = temporaryDirectory();
  node(program, "analyze", "--project-root", SHOP, "--entrypoints", path.join(SHOP, "entrypoints.yaml"), "--output-dir", output);
  const [run] = fs.readdirSync(output);
  assert.ok(run);
  return fs.readFileSync(path.join(output, run, "report.md"), "utf8").replace(/^- (実行 ID|開始時刻).*\n/gm, "");
}

test("ビルドした 1 つのファイルは、typescript だけがあれば、ソースと同じ結果になる", () => {
  const directory = temporaryDirectory();
  // 出力先が別なので、手元で npm run build が動いている間でも止めない（--bypass-lock）。
  node(path.join(ROOT, "node_modules/vite/bin/vite.js"), "build", ROOT, "--config", path.join(ROOT, "vite.config.ts"), "--outDir", path.join(directory, "dist"), "--bypass-lock");
  assert.deepEqual(fs.readdirSync(path.join(directory, "dist")).sort(), ["LICENSE", "fsa.mjs"]);
  fs.mkdirSync(path.join(directory, "node_modules"));
  fs.symlinkSync(path.join(ROOT, "node_modules/typescript"), path.join(directory, "node_modules/typescript"));

  const built = path.join(directory, "dist/fsa.mjs");
  assert.match(fs.readFileSync(built, "utf8"), /^#!\/usr\/bin\/env node\n[^]*Copyright Eemeli Aro/);
  assert.equal(reportOf(built), reportOf(path.join(ROOT, "src/cli.ts")));
});
