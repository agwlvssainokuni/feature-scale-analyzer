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
import { TOOL_VERSION } from "./core/version.ts";
import { OUTPUT_FORMATS } from "./output/results.ts";
import type { OutputFormat } from "./output/results.ts";
import { Exclude, GLOB_FIX, globProblem } from "./project/glob.ts";

/** analyze の引数。パスは書いたまま。 */
export interface AnalyzeOptions {
  projectRoot: string;
  entrypoints: string;
  platform: string | undefined;
  outputDir: string;
  formats: OutputFormat[];
  allocation: AllocationMode;
  excludes: Exclude[];
}

/** report の引数。パスは書いたまま。書いていないものは undefined で、元の実行のものを使う。 */
export interface ReportOptions {
  runDir: string;
  platform: string | undefined;
  outputDir: string | undefined;
  formats: OutputFormat[] | undefined;
  allocation: AllocationMode | undefined;
}

/** suggest-entrypoints の引数。パスは書いたまま。 */
export interface SuggestOptions {
  projectRoot: string;
  output: string;
  excludes: Exclude[];
}

/** 読み取ったコマンド。show は、使い方か版を尋ねられたときで、text を表示するだけで終わる。 */
export type Command =
  | { name: "analyze"; options: AnalyzeOptions }
  | { name: "report"; options: ReportOptions }
  | { name: "suggest-entrypoints"; options: SuggestOptions }
  | { name: "show"; text: string };

interface Option {
  /** 値の呼び名。 */
  value: string;
  help: string;
  isRequired?: true;
  /** 何度でも書けるか。 */
  isRepeatable?: true;
}

interface CommandSpec {
  summary: string;
  options: Readonly<Record<string, Option>>;
  read(values: Values): Command;
}

const DEFAULT_OUTPUT_DIR = "./fsa-out";
const DEFAULT_TEMPLATE = "./entrypoints.yaml";
const DEFAULT_FORMATS = "jsonl,csv,md";
const DEFAULT_ALLOCATION = "EQUAL_REACH";

const PROJECT_ROOT: Option = { value: "対象ルート", help: "解析するプロジェクトのディレクトリ（直下に tsconfig.json があること）", isRequired: true };
const EXCLUDE: Option = {
  value: "glob",
  help: `計測から外すファイルの glob（何度でも書けます）。対象ルートからの相対パス（/ 区切り）の全体に当て、
大文字と小文字を区別します。**：0 個以上のディレクトリ、*：/ を含まない 0 文字以上、?：/ 以外の 1 文字
（例：--exclude 'e2e/**' --exclude 'src/**/testing/**' --exclude vite.config.ts）。
外したファイルも型の解決には使います。どのファイルにも当たらない glob は警告にして続けます。`,
  isRepeatable: true,
};
const FORMAT_HELP = `出力の形式。${OUTPUT_FORMATS.join("・")} をカンマで並べる`;
const ALLOCATION_HELP = "複数の機能が使うコードの分け方。EQUAL_REACH（等分）か CALL_COUNT（機能ごとの呼び出しの数の比）";

const COMMANDS: Readonly<Record<string, CommandSpec>> = {
  analyze: {
    summary: "機能ごとの規模を計測する",
    options: {
      "--project-root": PROJECT_ROOT,
      "--entrypoints": { value: "定義", help: "エントリポイント定義（YAML か JSON）", isRequired: true },
      "--platform": { value: "基盤の定義", help: "基盤コード定義（YAML・JSON・CSV）。当たったコードは、どの機能の規模にも入れずに基盤の枠に数える" },
      "--output-dir": { value: "出力先", help: `出力先（既定は ${DEFAULT_OUTPUT_DIR}）` },
      "--format": { value: "形式", help: `${FORMAT_HELP}（既定は ${DEFAULT_FORMATS}）` },
      "--allocation": { value: "按分方式", help: `${ALLOCATION_HELP}。既定は ${DEFAULT_ALLOCATION}` },
      "--exclude": { ...EXCLUDE, help: `${EXCLUDE.help}\nいつも外すものは、エントリポイント定義の excludes に並べて書けます（両方に書けば合わせて外します）。` },
    },
    read: (values) => ({
      name: "analyze",
      options: {
        projectRoot: values.required("--project-root"),
        entrypoints: values.required("--entrypoints"),
        platform: values.one("--platform"),
        outputDir: values.one("--output-dir") ?? DEFAULT_OUTPUT_DIR,
        formats: readFormats(values.one("--format") ?? DEFAULT_FORMATS),
        allocation: readAllocation(values.one("--allocation") ?? DEFAULT_ALLOCATION),
        excludes: readExcludes(values.all("--exclude")),
      },
    }),
  },
  report: {
    summary: "保存してある実行の、按分と出力だけをやり直す（ソースは読み直さない）",
    options: {
      "--run-dir": { value: "実行のディレクトリ", help: "analyze か report が作った <出力先>/<実行 ID>。中は変えない", isRequired: true },
      "--platform": { value: "基盤の定義", help: "基盤コード定義（YAML・JSON・CSV）。既定は元の実行の規則" },
      "--output-dir": { value: "出力先", help: "出力先（既定は --run-dir の親のディレクトリ）" },
      "--format": { value: "形式", help: `${FORMAT_HELP}（既定は元の実行と同じ）` },
      "--allocation": { value: "按分方式", help: `${ALLOCATION_HELP}。既定は元の実行と同じ` },
    },
    read: (values) => {
      const formats = values.one("--format");
      const allocation = values.one("--allocation");
      return {
        name: "report",
        options: {
          runDir: values.required("--run-dir"),
          platform: values.one("--platform"),
          outputDir: values.one("--output-dir"),
          formats: formats === undefined ? undefined : readFormats(formats),
          allocation: allocation === undefined ? undefined : readAllocation(allocation),
        },
      };
    },
  },
  "suggest-entrypoints": {
    summary: "画面のルートを拾い、エントリポイント定義のひな形を書く",
    options: {
      "--project-root": PROJECT_ROOT,
      "--output": { value: "ファイル", help: `ひな形を書くファイル（既定は ${DEFAULT_TEMPLATE}）。既にあれば上書きしない` },
      "--exclude": EXCLUDE,
    },
    read: (values) => ({
      name: "suggest-entrypoints",
      options: { projectRoot: values.required("--project-root"), output: values.one("--output") ?? DEFAULT_TEMPLATE, excludes: readExcludes(values.all("--exclude")) },
    }),
  },
};

function overview(): string {
  const width = Math.max(...Object.keys(COMMANDS).map((name) => name.length));
  const lines = Object.entries(COMMANDS).map(([name, { summary }]) => `  ${name.padEnd(width)}  ${summary}\n`);
  return `使い方：fsa <サブコマンド> [引数]...\n${lines.join("")}引数は fsa <サブコマンド> --help で、版は fsa --version で確かめられます。\n`;
}

function usageOf(name: string, { summary, options }: CommandSpec): string {
  const entries = Object.entries(options);
  const shown = entries.map(([option, { value, isRequired, isRepeatable }]) => {
    const written = `${option} <${value}>`;
    return isRequired ? written : `[${written}]${isRepeatable ? "..." : ""}`;
  });
  const width = Math.max(...entries.map(([option]) => option.length));
  const lines = entries.map(([option, { help }]) => `  ${option.padEnd(width)}  ${help.replaceAll("\n", `\n${" ".repeat(width + 4)}`)}\n`);
  return `使い方：fsa ${name} ${shown.join(" ")}\n${summary}。\n\n${lines.join("")}`;
}

/** 引数の値。 */
class Values {
  private readonly values: ReadonlyMap<string, readonly string[]>;
  private readonly fix: string;

  constructor(values: ReadonlyMap<string, readonly string[]>, fix: string) {
    this.values = values;
    this.fix = fix;
  }

  all(name: string): readonly string[] {
    return this.values.get(name) ?? [];
  }

  one(name: string): string | undefined {
    return this.all(name)[0];
  }

  required(name: string): string {
    return this.one(name) ?? fail(`必須の引数がありません：${name}`, this.fix, name);
  }
}

function fail(reason: string, fix: string, item?: string): never {
  throw new InputError([{ reason, item, fix }]);
}

/** コマンドラインの引数を読む。 */
export function parseCommand(argv: readonly string[]): Command {
  const names = Object.keys(COMMANDS).join("・");
  const [name, ...rest] = argv;
  if (name === undefined) return fail(`サブコマンドがありません。使えるサブコマンドは ${names} です`, "使い方を fsa --help で確かめてください。");
  const asked = readInquiry(name, overview);
  if (asked) return asked;
  const spec = Object.hasOwn(COMMANDS, name) ? COMMANDS[name] : undefined;
  if (!spec) return fail(`知らないサブコマンドです：${name}。使えるサブコマンドは ${names} です`, "使い方を fsa --help で確かめてください。");

  const fix = `使い方を fsa ${name} --help で確かめてください。`;
  const values = new Map<string, string[]>();
  while (rest.length > 0) {
    const argument = rest.shift()!;
    const askedHere = readInquiry(argument, () => usageOf(name, spec));
    if (askedHere) return askedHere;
    const [, written = argument, attached] = /^(--[^=]*)=(.*)$/s.exec(argument) ?? [];
    const option = Object.hasOwn(spec.options, written) ? spec.options[written] : undefined;
    if (!option) return fail(`知らない引数です：${argument}`, fix, written);

    const value = attached ?? rest.shift();
    // 値を書き忘れて次の引数が続いているときも、値がないとみなす。空の glob は、glob の書き方の誤りとして知らせる。
    const isMissing = value === undefined || (attached === undefined && value.startsWith("--")) || (value === "" && option !== spec.options["--exclude"]);
    if (isMissing) return fail(`引数に値がありません：${written}`, fix, written);
    const known = values.get(written) ?? [];
    if (known.length > 0 && !option.isRepeatable) return fail(`同じ引数がくり返されています：${written}`, fix, written);
    values.set(written, [...known, value]);
  }
  return spec.read(new Values(values, fix));
}

/** 使い方か版を尋ねる引数なら、その答え。 */
function readInquiry(argument: string, usage: () => string): Command | undefined {
  if (argument === "--help" || argument === "-h") return { name: "show", text: usage() };
  if (argument === "--version" || argument === "-V") return { name: "show", text: `fsa ${TOOL_VERSION}\n` };
  return undefined;
}

function readFormats(text: string): OutputFormat[] {
  const names = text.split(",").map((name) => name.trim());
  const unknown = names.find((name) => !OUTPUT_FORMATS.some((format) => format === name));
  if (unknown !== undefined) return fail(`知らない出力の形式です：${unknown}`, `${OUTPUT_FORMATS.join("・")} から選び、カンマで並べてください（例：--format jsonl,md）。`, "--format");
  return OUTPUT_FORMATS.filter((format) => names.includes(format));
}

function readAllocation(text: string): AllocationMode {
  return ALLOCATION_MODES.find((mode) => mode === text) ?? fail(`知らない按分方式です：${text}`, `${ALLOCATION_MODES.join(" か ")} を指定してください。`, "--allocation");
}

function readExcludes(texts: readonly string[]): Exclude[] {
  const problems = texts.map((text) => globProblem(text, "除外のパターン")).flatMap((reason): Problem[] => (reason === undefined ? [] : [{ reason, item: "--exclude", fix: GLOB_FIX }]));
  if (problems.length > 0) throw new InputError(problems);
  return texts.map((text) => new Exclude(text, "OPTION"));
}
