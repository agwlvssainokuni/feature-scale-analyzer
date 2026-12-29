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

import { Fraction } from "../core/fraction.ts";

/** 出力する値。分数は、正確な値の文字列（`"10/3"`）で書く。 */
export type Value = string | number | boolean | null | Fraction | readonly Value[] | { readonly [key: string]: Value };

/** 1 件の記録。キーの順に書く。 */
export type Row = Readonly<Record<string, Value>>;

/** 字下げした、1 つの JSON の文書。 */
export function renderJson(value: Value): string {
  return `${JSON.stringify(plain(value), null, 2)}\n`;
}

/** 1 行に 1 件の JSON。0 件なら空。 */
export function renderJsonLines(rows: readonly Row[]): string {
  return rows.map((row) => `${JSON.stringify(plain(row))}\n`).join("");
}

function plain(value: Value): unknown {
  if (value instanceof Fraction) return value.toString();
  if (Array.isArray(value)) return value.map(plain);
  if (typeof value !== "object" || value === null) return value;
  return Object.fromEntries(Object.entries(value).map(([key, inner]) => [key, plain(inner)]));
}

/**
 * CSV（RFC 4180 の引用、LF）。0 件でも見出しは書く。
 * 表計算ソフトで式として動く文字で始まる文字列には、先頭に `'` を付ける。guarded は、付けた値があったか。
 */
export function renderCsv(columns: readonly string[], rows: readonly Row[]): { text: string; guarded: boolean } {
  let guarded = false;
  const cell = (value: Value | undefined): string => {
    let text = value === null || value === undefined ? "" : String(value);
    if (typeof value === "string" && /^[=+\-@\t\r]/.test(text)) {
      guarded = true;
      text = `'${text}`;
    }
    return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
  };
  const lines = [columns.join(), ...rows.map((row) => columns.map((column) => cell(row[column])).join())];
  return { text: `${lines.join("\n")}\n`, guarded };
}
