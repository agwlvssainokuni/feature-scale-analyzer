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

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { allocate } from "../src/allocation/allocate.ts";
import { main } from "../src/cli.ts";
import type { Environment } from "../src/environment.ts";
import { temporaryDirectory } from "./helpers.ts";

export const SHOP = path.join(import.meta.dirname, "..", "samples", "shop");

export interface Run {
  code: number;
  stdout: string;
  stderr: string;
  /** 結果のファイルの名前から中身へ。実行のディレクトリを作っていなければ undefined。 */
  results: Record<string, string> | undefined;
  directory: string | undefined;
}

/** 仮の出力先で fsa を動かす。 */
export function run(args: readonly string[], change: Partial<Environment> = {}): Run {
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

export function filesIn(directory: string): string[] {
  return fs
    .readdirSync(directory)
    .flatMap((name) => (fs.statSync(path.join(directory, name)).isDirectory() ? filesIn(path.join(directory, name)).map((inner) => `${name}/${inner}`) : [name]))
    .sort();
}

export const shop = (...more: string[]) => ["analyze", "--project-root", SHOP, "--entrypoints", path.join(SHOP, "entrypoints.yaml"), ...more];

/** レポートの、見出しの下の部分。 */
export function section(report: string, title: string): string {
  const from = report.indexOf(` ${title}\n`);
  assert.ok(from >= 0, `見出しがありません：${title}`);
  const rest = report.slice(from + title.length + 2);
  const end = rest.search(/^#{2,3} /m);
  return end < 0 ? rest : rest.slice(0, end);
}
