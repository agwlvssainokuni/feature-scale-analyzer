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

import fs from "node:fs";
import path from "node:path";
import { DeclaredCallees } from "../analysis/declared.ts";
import { readRoutes } from "../analysis/routes.ts";
import { Compiler } from "../compiler/compiler.ts";
import { InputError, errorName } from "../core/problems.ts";
import { visible } from "../core/text.ts";
import type { Environment } from "../environment.ts";
import type { SuggestOptions } from "../options.ts";
import { scanProject } from "../project/scan.ts";
import { screenNames } from "../reach/coverage.ts";
import { Codebase } from "../source/codebase.ts";
import { findCandidates } from "../suggest/candidates.ts";
import type { Suggestion } from "../suggest/candidates.ts";
import { renderTemplate } from "../suggest/template.ts";
import { warnAboutScan } from "./warnings.ts";

/** 画面のルートを拾い、エントリポイント定義のひな形を書く。 */
export function suggestEntrypoints({ projectRoot, output, excludes }: SuggestOptions, env: Environment): void {
  const file = path.resolve(env.cwd, output);
  // 解析の後で書けないと分かるのを避けるため、先に確かめる。
  if (fs.existsSync(file)) throw outputError(output, ALREADY_EXISTS);
  if (!fs.existsSync(path.dirname(file))) throw outputError(output, "出力先のディレクトリがありません");

  const { candidates, unusable } = readSuggestion(path.resolve(env.cwd, projectRoot), excludes, env);
  for (const route of unusable) {
    env.stderr(`警告：ルート ${visible(route.path)}（${visible(route.relativePath)}:${route.line}、${visible(screenNames(route))}）は、描く部品が単位に当たらないので候補にしていません。\n`);
  }
  try {
    fs.writeFileSync(file, renderTemplate(candidates), { encoding: "utf8", flag: "wx" });
  } catch (e) {
    const name = errorName(e);
    throw outputError(output, name === "EEXIST" ? ALREADY_EXISTS : `出力先に書き込めません（${name}）`);
  }
  env.stdout(candidates.length > 0 ? `候補は ${candidates.length} 件です（ルートのパスごとに 1 件）\n` : "候補がありませんでした。機能を手で書いてください（読めないルートの書き方は、仕様書の制限にあります）\n");
  env.stdout(`ひな形を書きました：${visible(output)}\n`);
}

function readSuggestion(projectRoot: string, excludes: SuggestOptions["excludes"], env: Environment): Suggestion {
  const compiler = new Compiler();
  try {
    const scan = scanProject(compiler, projectRoot, excludes);
    warnAboutScan(scan, env);
    const codebase = new Codebase(compiler, scan);
    const { files } = codebase;
    const failures = files.filter((f) => f.failure !== undefined).length;
    env.stdout(`対象のファイルを読みました（ファイル ${files.length} 件、単位 ${files.reduce((n, f) => n + f.units.length, 0)} 件${failures > 0 ? `、解析不可 ${failures} 件` : ""}）\n`);
    return findCandidates(readRoutes(codebase, new DeclaredCallees(codebase)).routes);
  } finally {
    compiler.close();
  }
}

const ALREADY_EXISTS = "出力先に同じ名前のファイルがあります（上書きしません）";

function outputError(file: string, reason: string): InputError {
  return new InputError([{ reason, file, item: "--output", fix: "既にあるディレクトリの中の、まだないファイルを --output に指定してください。" }]);
}
