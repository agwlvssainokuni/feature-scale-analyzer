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
import { after } from "node:test";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { Compiler } from "../src/compiler/compiler.ts";
import { InputError } from "../src/core/problems.ts";
import type { Problem } from "../src/core/problems.ts";
import type { Glob } from "../src/project/glob.ts";
import { scanProject } from "../src/project/scan.ts";
import { Codebase } from "../src/source/codebase.ts";

/** 入力の誤りを投げるはずの処理を動かし、その問題を返す。 */
export function problemsOf(run: () => unknown): readonly Problem[] {
  try {
    run();
  } catch (e) {
    if (e instanceof InputError) return e.problems;
    throw e;
  }
  throw new Error("入力の誤りになりませんでした");
}

const TSCONFIG = JSON.stringify({
  compilerOptions: { target: "es2023", lib: ["es2023"], module: "esnext", moduleResolution: "bundler", jsx: "preserve", strict: true, noEmit: true, types: [] },
  include: ["**/*"],
});

const directories: string[] = [];
let shared: Compiler | undefined;

after(() => {
  shared?.close();
  for (const directory of directories) fs.rmSync(directory, { recursive: true, force: true });
});

/** テストのファイルごとに 1 つだけ起動するコンパイラ。 */
export function compiler(): Compiler {
  return (shared ??= new Compiler());
}

export function temporaryDirectory(): string {
  const directory = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), "fsa-test-")));
  directories.push(directory);
  return directory;
}

export type Files = Readonly<Record<string, string | Uint8Array>>;

/** ファイルを置いた仮のプロジェクトを作り、その場所を返す。tsconfig.json を書かなければ、すべてのファイルを含むものを置く。 */
export function projectWith(files: Files): string {
  const root = temporaryDirectory();
  for (const [name, content] of Object.entries({ "tsconfig.json": TSCONFIG, ...files })) {
    const file = path.join(root, name);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, content);
  }
  return root;
}

export function codebaseOf(files: Files, excludes: readonly Glob[] = []): Codebase {
  return new Codebase(compiler(), scanProject(compiler(), projectWith(files), excludes));
}
