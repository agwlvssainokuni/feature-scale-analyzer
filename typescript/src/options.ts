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
import { ALLOCATION_MODES } from "./allocation/allocate.ts";
import type { AllocationMode } from "./allocation/allocate.ts";
import { InputError } from "./core/problems.ts";
import type { Problem } from "./core/problems.ts";
import { OUTPUT_FORMATS } from "./output/results.ts";
import type { OutputFormat } from "./output/results.ts";
import { Exclude, GLOB_FIX, globProblem } from "./project/glob.ts";

export const USAGE = `使い方：fsa analyze --project-root <対象ルート> --entrypoints <エントリポイント定義> [--platform <基盤コード定義>] [--output-dir <出力先>] [--format <形式>] [--allocation <按分方式>] [--exclude <glob>]...
  --project-root  解析するプロジェクトのディレクトリ（直下に tsconfig.json があること）
  --entrypoints   エントリポイント定義（YAML か JSON）
  --platform      基盤コード定義（YAML・JSON・CSV）。当たったコードは、どの機能の規模にも入れずに基盤の枠に数える
  --output-dir    出力先（既定は ./fsa-out）
  --format        出力の形式。jsonl・json・csv・md をカンマで並べる（既定は jsonl,csv,md）
  --allocation    複数の機能が使うコードの分け方。EQUAL_REACH（等分。既定）か CALL_COUNT（機能ごとの呼び出しの数の比）
  --exclude       計測から外すファイルの glob（何度でも書けます）。対象ルートからの相対パス（/ 区切り）の全体に当て、
                  大文字と小文字を区別します。**：0 個以上のディレクトリ、*：/ を含まない 0 文字以上、?：/ 以外の 1 文字
                  （例：--exclude 'e2e/**' --exclude 'src/**/testing/**' --exclude vite.config.ts）。
                  外したファイルも型の解決には使います。どのファイルにも当たらない glob は警告にして続けます。
                  いつも外すものは、エントリポイント定義の excludes に並べて書けます（両方に書けば合わせて外します）。
`;

const USAGE_FIX = "使い方を fsa analyze --help で確かめてください。";
const DEFAULT_OUTPUT = "./fsa-out";

/** analyze の引数（書いたまま）。 */
export interface Options {
  projectRoot: string;
  entrypoints: string;
  platform: string | undefined;
  outputDir: string;
  formats: OutputFormat[];
  allocation: AllocationMode;
  excludes: Exclude[];
}

const NAMES = ["--project-root", "--entrypoints", "--platform", "--output-dir", "--format", "--allocation", "--exclude"] as const;
type Name = (typeof NAMES)[number];

/** コマンドラインの引数を読む。使い方を尋ねていれば "HELP"。 */
export function parseOptions(argv: readonly string[]): Options | "HELP" {
  const fail = (reason: string, item?: string): never => {
    throw new InputError([{ reason, item, fix: USAGE_FIX }]);
  };
  const [command, ...rest] = argv;
  if (command === undefined) return fail("サブコマンドがありません。使えるサブコマンドは analyze です");
  if (isHelp(command)) return "HELP";
  if (command !== "analyze") return fail(`知らないサブコマンドです：${command}。使えるサブコマンドは analyze です`);

  const values = new Map<Name, string[]>();
  while (rest.length > 0) {
    const argument = rest.shift()!;
    if (isHelp(argument)) return "HELP";
    const [, written = argument, attached] = /^(--[^=]*)=(.*)$/s.exec(argument) ?? [];
    const name = NAMES.find((n) => n === written);
    if (!name) return fail(`知らない引数です：${argument}`, written);

    const value = attached ?? rest.shift();
    // 値を書き忘れて次の引数が続いているときも、値がないとみなす。空の glob は、glob の書き方の誤りとして知らせる。
    const isMissing = value === undefined || (attached === undefined && value.startsWith("--")) || (value === "" && name !== "--exclude");
    if (isMissing) return fail(`引数に値がありません：${name}`, name);
    const known = values.get(name) ?? [];
    if (known.length > 0 && name !== "--exclude") return fail(`同じ引数がくり返されています：${name}`, name);
    values.set(name, [...known, value]);
  }

  const required = (name: Name): string => values.get(name)?.[0] ?? fail(`必須の引数がありません：${name}`, name);
  return {
    projectRoot: required("--project-root"),
    entrypoints: required("--entrypoints"),
    platform: values.get("--platform")?.[0],
    outputDir: values.get("--output-dir")?.[0] ?? DEFAULT_OUTPUT,
    formats: readFormats(values.get("--format")?.[0]),
    allocation: readAllocation(values.get("--allocation")?.[0]),
    excludes: readGlobs(values.get("--exclude") ?? []),
  };
}

function isHelp(argument: string): boolean {
  return argument === "--help" || argument === "-h";
}

function readFormats(text = "jsonl,csv,md"): OutputFormat[] {
  const names = text.split(",").map((name) => name.trim());
  const unknown = names.find((name) => !OUTPUT_FORMATS.some((format) => format === name));
  if (unknown !== undefined) {
    throw new InputError([{ reason: `知らない出力の形式です：${unknown}`, item: "--format", fix: `${OUTPUT_FORMATS.join("・")} から選び、カンマで並べてください（例：--format jsonl,md）。` }]);
  }
  return OUTPUT_FORMATS.filter((format) => names.includes(format));
}

function readAllocation(text: string | undefined): AllocationMode {
  if (text === undefined) return "EQUAL_REACH";
  const mode = ALLOCATION_MODES.find((m) => m === text);
  if (!mode) throw new InputError([{ reason: `知らない按分方式です：${text}`, item: "--allocation", fix: `${ALLOCATION_MODES.join(" か ")} を指定してください。` }]);
  return mode;
}

function readGlobs(texts: readonly string[]): Exclude[] {
  const problems = texts.map((text) => globProblem(text, "除外のパターン")).flatMap((reason): Problem[] => (reason === undefined ? [] : [{ reason, item: "--exclude", fix: GLOB_FIX }]));
  if (problems.length > 0) throw new InputError(problems);
  return texts.map((text) => new Exclude(text, "OPTION"));
}
