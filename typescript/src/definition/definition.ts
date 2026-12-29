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
import { InputError, errorName } from "../core/problems.ts";
import { GLOB_FIX, Glob, globProblem } from "../project/glob.ts";
import { readDocument } from "./document.ts";
import type { Entry } from "./document.ts";

/** 機能の起点。route は画面のルートのパス、unit は `<対象ルートからの相対パス>#<関数の名前>`。 */
export interface Entrypoint {
  kind: "route" | "unit";
  text: string;
  /** 定義の中の場所と行（起点の誤りを知らせるのに使う）。 */
  item: string;
  line: number | undefined;
}

export interface Feature {
  featureId: string;
  description: string | undefined;
  /** 書いた順。このツールの使う起点がなければ空（0 行の機能として結果に載る）。 */
  entrypoints: Entrypoint[];
}

export interface Definition {
  /** 書いた順。 */
  features: Feature[];
  /** わざとどの機能にも割り当てないルート（書いたまま）。 */
  ignoredRoutes: string[];
  excludes: Glob[];
}

const SIZE_LIMIT = 10 * 1024 * 1024;
const FORMATS: Readonly<Record<string, "YAML" | "JSON">> = { ".yaml": "YAML", ".yml": "YAML", ".json": "JSON" };

/** 起点のキー。method は Java 版のもので、このツールは読み飛ばす。 */
const ENTRYPOINT_KEYS = ["route", "unit", "method"] as const;
const ENTRYPOINT_EXAMPLES = "- route: /orders（画面のルート）か - unit: src/orders/export.ts#exportCsv（関数）";
const ENTRYPOINTS_FIX = `entrypoints に ${ENTRYPOINT_EXAMPLES} を 1 件以上書いてください。`;
const UNIT_FIX = "unit には <対象ルートからの相対パス>#<名前>（例：src/orders/export.ts#exportCsv）を、空白を含めずに書いてください。";
const FEATURE_ID_FIX = "featureId には、英数字・_・- の 1〜64 文字を書いてください。";
const FEATURES_FIX = "features に機能を 1 件以上書いてください。";

/** エントリポイント定義のファイルを読む。name は誤りの文に出す名前（利用者が書いたままのパス）。 */
export function loadDefinition(file: string, name: string): Definition {
  const fail = (reason: string, fix: string): never => {
    throw new InputError([{ reason, fix, file: name, item: "--entrypoints" }]);
  };
  const format = FORMATS[path.extname(file).toLowerCase()];
  if (!format) return fail("エントリポイント定義の拡張子が .yaml・.yml・.json のどれでもありません", "YAML（.yaml・.yml）か JSON（.json）のファイルを指定してください。");
  let bytes: Uint8Array;
  try {
    if (fs.statSync(file).size > SIZE_LIMIT) return fail("エントリポイント定義が 10 MB を超えています", "10 MB 以下のファイルにしてください。");
    bytes = fs.readFileSync(file);
  } catch (e) {
    if (e instanceof InputError) throw e;
    return fail(`エントリポイント定義を読めません（${errorName(e)}）`, "読めるエントリポイント定義のファイルを指定してください。");
  }
  let text: string;
  try {
    text = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    return fail("エントリポイント定義が UTF-8 ではありません", "文字コードを UTF-8 にして保存し直してください。");
  }
  return parseDefinition(text, name, format);
}

export function parseDefinition(text: string, name: string, format: "YAML" | "JSON" = "YAML"): Definition {
  return readDocument(text, name, format, readDefinition);
}

function readDefinition(root: Entry): Definition {
  const definition: Definition = { features: [], ignoredRoutes: [], excludes: [] };
  const fields = root.fields;
  if (!fields) {
    root.report("最上位が対応表（マップ）ではありません", "最上位に features を書いてください。");
    return definition;
  }
  fields.allowOnly(["schemaVersion", "features", "ignoredRoutes", "excludes"]);

  const version = fields.get("schemaVersion");
  if (version && !/^1(\.[0-9]+)*$/.test(version.string ?? version.numberText ?? "")) {
    version.report("schemaVersion が 1 系の版（1・1.0 など）ではありません", 'schemaVersion には "1.0" を書いてください。');
  }

  const features = fields.get("features");
  if (features) definition.features = readFeatures(features);
  else root.report("必須の項目 features がありません", FEATURES_FIX);

  const ignored = fields.get("ignoredRoutes");
  if (ignored) definition.ignoredRoutes = readIgnoredRoutes(ignored);

  const excludes = fields.get("excludes");
  if (excludes) definition.excludes = readExcludes(excludes);
  return definition;
}

/** 1 件以上の並びの要素。並びでないか空なら、誤りにして空の並びを返す。 */
function elementsOf(entry: Entry, name: string, fix: string): Entry[] {
  const elements = entry.elements ?? [];
  if (elements.length === 0) entry.report(`${name} が 1 件以上の並びではありません`, fix);
  return elements;
}

/** 空でもよい並びの要素。並びでなければ、誤りにして空の並びを返す。 */
function optionalElementsOf(entry: Entry, name: string, fix: string): Entry[] {
  if (!entry.elements) entry.report(`${name} が並びではありません`, fix);
  return entry.elements ?? [];
}

function readFeatures(entry: Entry): Feature[] {
  const features: Feature[] = [];
  const known = new Set<string>();
  /** 起点を書いたつもりの数。誤りのある起点も数え、使う起点がないという誤りを重ねて出さないようにする。 */
  let written = 0;
  let skipped = 0;
  for (const element of elementsOf(entry, "features", FEATURES_FIX)) {
    const fields = element.fields;
    if (!fields) {
      element.report("機能が対応表（マップ）ではありません", "featureId と entrypoints を持つ対応表で書いてください。");
      written += 1;
      continue;
    }
    fields.allowOnly(["featureId", "description", "entrypoints"], {
      routes: "routes は使えません。entrypoints に「- route: /orders」のように書いてください。",
      units: "units は使えません。entrypoints に「- unit: src/orders/export.ts#exportCsv」のように書いてください。",
    });

    const id = fields.get("featureId");
    const featureId = id?.string;
    if (!id) element.report("必須の項目 featureId がありません", FEATURE_ID_FIX);
    else if (featureId === undefined || !/^[A-Za-z0-9_-]{1,64}$/.test(featureId)) id.report("featureId の形が正しくありません", FEATURE_ID_FIX);
    else if (known.has(featureId)) id.report(`featureId ${featureId} が重なっています`, "featureId をファイルの中で一意にしてください。");
    else known.add(featureId);

    const description = fields.get("description");
    if (description && !description.isNull && description.string === undefined) description.report("description が文字列ではありません", "description は文字列で書いてください。");

    const list = fields.get("entrypoints");
    if (!list) {
      element.report("必須の項目 entrypoints がありません", ENTRYPOINTS_FIX);
      written += 1;
    }
    const read = list ? readEntrypoints(list) : { entrypoints: [], skipped: 0, total: 0 };
    written += read.total;
    skipped += read.skipped;
    features.push({ featureId: featureId ?? "", description: description?.string, entrypoints: read.entrypoints });
  }
  if (written > 0 && written === skipped) {
    entry.report(
      "route と unit の起点が 1 つもありません（定義を取り違えていませんか）",
      `TypeScript の起点を、${ENTRYPOINT_EXAMPLES} の形で書いてください。`,
    );
  }
  return features;
}

/** 機能の起点を読む。skipped は、ほかの言語のものとして読み飛ばした数。 */
function readEntrypoints(list: Entry): { entrypoints: Entrypoint[]; skipped: number; total: number } {
  const entrypoints: Entrypoint[] = [];
  const known = new Set<string>();
  let skipped = 0;
  const elements = elementsOf(list, "entrypoints", ENTRYPOINTS_FIX);
  for (const element of elements) {
    const fields = element.fields;
    if (!fields) {
      element.report("起点が対応表（マップ）ではありません", `${ENTRYPOINT_EXAMPLES} のように書いてください。`);
      continue;
    }
    fields.allowOnly(ENTRYPOINT_KEYS, { path: "path は使えません。「- route: /orders」のように書いてください。" });
    const used = ENTRYPOINT_KEYS.filter((key) => fields.get(key));
    const [kind] = used;
    if (kind === undefined || used.length > 1) {
      // 知らないキーだけを書いた起点は、上の誤りで足りる。
      if (kind !== undefined || fields.entries.size === 0) element.report("起点に route・unit・method のどれか 1 つだけを書いていません", `${ENTRYPOINT_EXAMPLES} のように、1 件に 1 つだけ書いてください。`);
      continue;
    }
    const value = fields.get(kind)!;
    const text = value.string;
    if (text === undefined || text.trim() === "") {
      value.report(`${kind} が空でない文字列ではありません`, kind === "unit" ? UNIT_FIX : `${ENTRYPOINT_EXAMPLES} のように書いてください。`);
    } else if (known.has(`${kind} ${text}`)) {
      value.report(`起点 ${kind}: ${text} が同じ機能の中で重なっています`, "同じ起点は、機能の中で 1 度だけ書いてください。");
    } else if (kind === "unit" && !/^[^#\s]+#[^#\s]+$/u.test(text)) {
      value.report(`unit の値 ${text} が${/\s/u.test(text) ? "空白を含んでいます" : "<相対パス>#<名前> の形ではありません"}`, UNIT_FIX);
    } else {
      known.add(`${kind} ${text}`);
      if (kind === "method") skipped += 1;
      else entrypoints.push({ kind, text, item: value.item, line: value.line });
    }
  }
  return { entrypoints, skipped, total: Math.max(elements.length, 1) };
}

function readIgnoredRoutes(entry: Entry): string[] {
  const fix = "ignoredRoutes には、ルートのパスを「- /admin」のように並べて書いてください。";
  const paths: string[] = [];
  for (const element of optionalElementsOf(entry, "ignoredRoutes", fix)) {
    const text = element.string;
    if (text === undefined || text.trim() === "") element.report("ignoredRoutes の値が空でない文字列ではありません", fix);
    else if (paths.includes(text)) element.report(`ignoredRoutes の値 ${text} が重なっています`, "同じパスは 1 度だけ書いてください。");
    else paths.push(text);
  }
  return paths;
}

function readExcludes(entry: Entry): Glob[] {
  const globs: Glob[] = [];
  for (const element of optionalElementsOf(entry, "excludes", "excludes には、除外のパターンを「- e2e/**」のように並べて書いてください。")) {
    const text = element.string;
    const problem = text === undefined ? "excludes の値が文字列ではありません" : globProblem(text);
    if (text === undefined || problem !== undefined) element.report(problem!, GLOB_FIX);
    else if (globs.some((g) => g.text === text)) element.report(`excludes の値 ${text} が重なっています`, "同じパターンは 1 度だけ書いてください。");
    else globs.push(new Glob(text, "DEFINITION"));
  }
  return globs;
}
