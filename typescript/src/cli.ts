#!/usr/bin/env node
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
import { randomBytes } from "node:crypto";
import fs from "node:fs";
import { allocate } from "./allocation/allocate.ts";
import { analyze } from "./commands/analyze.ts";
import { report } from "./commands/report.ts";
import { suggestEntrypoints } from "./commands/suggest.ts";
import { InputError, describeProblems } from "./core/problems.ts";
import { visible } from "./core/text.ts";
import type { Environment } from "./environment.ts";
import { parseCommand } from "./options.ts";
import type { RunDirectory } from "./output/runDirectory.ts";

export const EXIT_OK = 0;
export const EXIT_INPUT_ERROR = 1;
export const EXIT_UNBALANCED = 2;
export const EXIT_INTERNAL_ERROR = 3;

/** 引数を読んでコマンドを動かし、終了コードを返す。 */
export function main(argv: readonly string[], env: Environment): number {
  let directory: string | undefined;
  const onCreate = (created: RunDirectory) => (directory = created.path);
  try {
    const command = parseCommand(argv);
    switch (command.name) {
      case "help":
        env.stdout(command.text);
        return EXIT_OK;
      case "suggest-entrypoints":
        suggestEntrypoints(command.options, env);
        return EXIT_OK;
      case "analyze":
        return analyze(command.options, env, onCreate) ? EXIT_OK : EXIT_UNBALANCED;
      case "report":
        return report(command.options, env, onCreate) ? EXIT_OK : EXIT_UNBALANCED;
    }
  } catch (e) {
    if (e instanceof InputError) {
      env.stderr(describeProblems(e.problems));
      return EXIT_INPUT_ERROR;
    }
    const { name, message } = e instanceof Error ? e : new Error(String(e));
    env.stderr(`内部エラー：${visible(name)}: ${visible(message)}\n`);
    if (directory !== undefined) env.stderr(`途中まで書いた実行のディレクトリを残しました：${visible(directory)}\n`);
    return EXIT_INTERNAL_ERROR;
  }
}

/** このファイルを直に起動したか。`import.meta.main` は Node.js 24.2 からなので、起動したファイルの場所で見分ける。 */
function isStarted(): boolean {
  const [, script] = process.argv;
  return script !== undefined && fs.existsSync(script) && fs.realpathSync(script) === import.meta.filename;
}

if (isStarted()) {
  process.exitCode = main(process.argv.slice(2), {
    stdout: (text) => process.stdout.write(text),
    stderr: (text) => process.stderr.write(text),
    cwd: process.cwd(),
    now: () => new Date(),
    randomBytes: () => randomBytes(4),
    allocate,
  });
}
