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

const SIZE_LIMIT = 10 * 1024 * 1024;

export type Format = "YAML" | "JSON" | "CSV";
const FORMATS: Readonly<Record<string, Format>> = { ".yaml": "YAML", ".yml": "YAML", ".json": "JSON", ".csv": "CSV" };
const NAMES: Readonly<Record<Format, string>> = { YAML: "YAML（.yaml・.yml）", JSON: "JSON（.json）", CSV: "CSV（.csv）" };

/** 定義のファイルの種類。 */
export interface FileKind<F extends Format> {
  /** 誤りの文で使う呼び名。 */
  title: string;
  /** ファイルを指定する引数。 */
  option: string;
  formats: readonly F[];
}

/** 定義のファイルの中身を読む。name は誤りの文に出す名前（利用者が書いたままのパス）。 */
export function readDefinitionFile<F extends Format>(file: string, name: string, { title, option, formats }: FileKind<F>): { text: string; format: F } {
  const fail = (reason: string, fix: string): never => {
    throw new InputError([{ reason: `${title}${reason}`, fix, file: name, item: option }]);
  };
  const extensions = Object.keys(FORMATS).filter((extension) => formats.some((f) => f === FORMATS[extension]));
  const format = formats.find((f) => f === FORMATS[path.extname(file).toLowerCase()]);
  if (!format) return fail(`の拡張子が ${extensions.join("・")} のどれでもありません`, `${formats.map((f) => NAMES[f]).join("・")} のファイルを指定してください。`);
  let bytes: Uint8Array;
  try {
    if (fs.statSync(file).size > SIZE_LIMIT) return fail("が 10 MB を超えています", "10 MB 以下のファイルにしてください。");
    bytes = fs.readFileSync(file);
  } catch (e) {
    if (e instanceof InputError) throw e;
    return fail(`を読めません（${errorName(e)}）`, `読める${title}のファイルを指定してください。`);
  }
  try {
    return { text: new TextDecoder("utf-8", { fatal: true }).decode(bytes), format };
  } catch {
    return fail("が UTF-8 ではありません", "文字コードを UTF-8 にして保存し直してください。");
  }
}
