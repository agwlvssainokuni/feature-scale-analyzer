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

import { InputError } from "../core/problems.ts";
import type { Problem } from "../core/problems.ts";
import { GLOB_FIX, globProblem } from "../project/glob.ts";
import { CsvError, parseCsv } from "./csv.ts";
import type { CsvRow } from "./csv.ts";
import { checkSchemaVersion, readDocument } from "./document.ts";
import type { Entry } from "./document.ts";
import { readDefinitionFile } from "./file.ts";

/** 基盤コード定義の規則。当たったコードは、どの機能の規模にも入れない。 */
export interface PlatformRule {
  ruleId: string;
  /** file は相対パスに当てる glob、unit は単位のシグネチャ。 */
  kind: "file" | "unit";
  pattern: string;
}

/** 規則のキー。class と method は Java 版のもので、このツールは読み飛ばす。 */
const TARGET_KEYS = ["file", "unit", "class", "method"] as const;
type TargetKey = (typeof TARGET_KEYS)[number];
const CLASS_KEYS = ["package", "fqcn", "suffix", "annotation"];

/** CSV の粒度と当て方の組。 */
const CSV_TARGETS: Readonly<Record<string, TargetKey>> = {
  "FILE,GLOB": "file",
  "UNIT,SIGNATURE": "unit",
  "CLASS,PACKAGE": "class",
  "CLASS,FQCN": "class",
  "CLASS,SUFFIX": "class",
  "CLASS,ANNOTATION": "class",
  "METHOD,SIGNATURE": "method",
};
const CSV_HEADER = "id,granularity,matchBy,pattern";

const RULES_FIX = "rules に規則の並びを書いてください（0 件なら rules: []）。";
const EXAMPLES = '- file: "src/shared/**"（ファイル）か - unit: src/app/Layout.tsx#Layout（関数）';
const TARGET_FIX = `${EXAMPLES} のように、1 つの規則に 1 つだけ書いてください。`;
const UNIT_FIX = "unit には <対象ルートからの相対パス>#<名前>（例：src/app/Layout.tsx#Layout）を、空白を含めずに書いてください。";
const CLASS_FIX = `class には ${CLASS_KEYS.join("・")} のどれか 1 つだけを書いてください（Java 版だけが使います）。`;
const ID_FIX = "id には、英数字・_・- の 1〜64 文字を、ファイルの中で一意に書いてください（省いた規則には rule-<並びの番号> が付きます）。";

/** 基盤コード定義のファイル（YAML・JSON・CSV）を読む。どの形式でも、同じ内容なら同じ規則になる。 */
export function loadPlatformRules(file: string, name: string): PlatformRule[] {
  const { text, format } = readDefinitionFile(file, name, { title: "基盤コード定義", option: "--platform", formats: ["YAML", "JSON", "CSV"] });
  return parsePlatformRules(text, name, format);
}

export function parsePlatformRules(text: string, name: string, format: "YAML" | "JSON" | "CSV" = "YAML"): PlatformRule[] {
  return format === "CSV" ? readCsv(text, name) : readDocument(text, name, format, readRules);
}

/** 誤りを、書いてある場所とともに記録する。 */
type Report = (reason: string, fix: string) => void;

/** 規則を 1 つずつ確かめて集める。形式によらないところを受け持つ。 */
class RuleCollector {
  readonly rules: PlatformRule[] = [];
  private readonly ids = new Set<string>();
  private count = 0;
  private skipped = 0;

  /** 次の規則の id を決める。省いていれば、並びの番号から作る。 */
  nextId(written: string | undefined, report: Report): string {
    this.count += 1;
    const id = written ?? `rule-${this.count}`;
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(id)) report(`規則の id ${id} の形が正しくありません`, ID_FIX);
    else if (this.ids.has(id)) report(`規則の id ${id} が重なっています`, ID_FIX);
    this.ids.add(id);
    return id;
  }

  add(ruleId: string, kind: TargetKey, pattern: string, report: Report): void {
    const problem = patternProblem(kind, pattern);
    if (problem) report(...problem);
    if (kind === "class" || kind === "method") this.skipped += 1;
    else if (!problem) this.rules.push({ ruleId, kind, pattern });
  }

  /** Java の規則だけの定義は、取り違えとみなす。 */
  checkUsed(report: Report): void {
    if (this.count > 0 && this.count === this.skipped) report("file と unit の規則が 1 つもありません（定義を取り違えていませんか）", TARGET_FIX);
  }
}

/** パターンの書き方の誤りと直し方。正しければ undefined。 */
export function patternProblem(kind: TargetKey, pattern: string): [reason: string, fix: string] | undefined {
  if (kind === "file") {
    const reason = globProblem(pattern, "file のパターン");
    return reason === undefined ? undefined : [reason, GLOB_FIX];
  }
  if (pattern.trim() === "") return [`${kind} が空です`, kind === "unit" ? UNIT_FIX : "Java 版の規則の値を書いてください。"];
  if (kind === "unit" && !/^[^#\s]+#[^#\s]+$/u.test(pattern)) {
    return [`unit の値 ${pattern} が${/\s/u.test(pattern) ? "空白を含んでいます" : "<相対パス>#<名前> の形ではありません"}`, UNIT_FIX];
  }
  return undefined;
}

function readRules(root: Entry): PlatformRule[] {
  const fields = root.fields;
  if (!fields) {
    root.report("最上位が対応表（マップ）ではありません", RULES_FIX);
    return [];
  }
  fields.allowOnly(["schemaVersion", "rules"]);
  checkSchemaVersion(fields);
  const list = fields.get("rules");
  if (!list?.elements) {
    if (list) list.report("rules が並びではありません", RULES_FIX);
    else root.report("必須の項目 rules がありません", RULES_FIX);
    return [];
  }

  const collector = new RuleCollector();
  for (const element of list.elements) readRule(element, collector);
  collector.checkUsed((reason, fix) => list.report(reason, fix));
  return collector.rules;
}

function readRule(element: Entry, collector: RuleCollector): void {
  const fields = element.fields;
  const id = fields?.get("id");
  if (id && !id.isNull && id.string === undefined) id.report("id が文字列ではありません", ID_FIX);
  const ruleId = collector.nextId(id?.string, (reason, fix) => (id ?? element).report(reason, fix));
  if (!fields) {
    element.report("規則が対応表（マップ）ではありません", TARGET_FIX);
    return;
  }
  fields.allowOnly(["id", ...TARGET_KEYS]);
  const used = TARGET_KEYS.filter((key) => fields.get(key));
  const [kind] = used;
  if (kind === undefined || used.length > 1) {
    element.report(`規則に ${TARGET_KEYS.join("・")} のちょうど 1 つが書かれていません`, TARGET_FIX);
    return;
  }
  const value = kind === "class" ? readClass(fields.get(kind)!) : fields.get(kind)!;
  if (!value) return;
  if (value.string === undefined) value.report(`${kind} の値が文字列ではありません`, kind === "unit" ? UNIT_FIX : TARGET_FIX);
  else collector.add(ruleId, kind, value.string, (reason, fix) => value.report(reason, fix));
}

/** class の中に書いた値。 */
function readClass(entry: Entry): Entry | undefined {
  const fields = entry.fields;
  if (!fields) return entry.report("class が対応表（マップ）ではありません", CLASS_FIX);
  fields.allowOnly(CLASS_KEYS);
  const [value, second] = CLASS_KEYS.flatMap((key) => fields.get(key) ?? []);
  if (!value || second) return entry.report("class に当て方がちょうど 1 つ書かれていません", CLASS_FIX);
  return value;
}

function readCsv(text: string, file: string): PlatformRule[] {
  const problems: Problem[] = [];
  const reportAt = (line?: number, item?: string): Report => (reason, fix) => problems.push({ reason, fix, file, line, item });
  const collector = new RuleCollector();
  readRows(csvRows(text, reportAt), collector, reportAt);
  if (problems.length > 0) throw new InputError(problems);
  return collector.rules;
}

type ReportAt = (line?: number, item?: string) => Report;

function csvRows(text: string, reportAt: ReportAt): CsvRow[] {
  const headerFix = `最初の行に ${CSV_HEADER} と書いてください。`;
  let rows: CsvRow[];
  try {
    rows = parseCsv(text).filter((row) => row.values.some((v) => v !== ""));
  } catch (e) {
    if (!(e instanceof CsvError)) throw e;
    reportAt(e.line)(`CSV として読めません（${e.message}）`, "二重引用符で囲んだ値の書き方を確かめてください。");
    return [];
  }
  const [header, ...rest] = rows;
  if (!header) reportAt()("中身がありません", headerFix);
  else if (header.values.join() !== CSV_HEADER) reportAt(header.line)("見出しの行が正しくありません", headerFix);
  else return rest;
  return [];
}

function readRows(rows: readonly CsvRow[], collector: RuleCollector, reportAt: ReportAt): void {
  for (const { line, values } of rows) {
    const [id = "", granularity = "", matchBy = "", pattern = ""] = values;
    const ruleId = collector.nextId(id === "" ? undefined : id, reportAt(line, "id"));
    const kind = CSV_TARGETS[`${granularity},${matchBy}`];
    if (values.length !== CSV_HEADER.split(",").length) {
      reportAt(line)(`列の数が ${values.length} です`, `4 列（${CSV_HEADER}）で書いてください。カンマを含む値は二重引用符で囲みます。`);
    } else if (!kind) {
      reportAt(line, "granularity")(`粒度と当て方の組 ${granularity},${matchBy} が正しくありません`, `${Object.keys(CSV_TARGETS).join("・")} のどれかを書いてください。`);
    } else collector.add(ruleId, kind, pattern, reportAt(line, "pattern"));
  }
  collector.checkUsed(reportAt());
}
