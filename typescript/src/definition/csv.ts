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

export interface CsvRow {
  /** 行の始まり（引用の中の改行も数えた、ファイルの行）。 */
  line: number;
  values: string[];
}

/** CSV として読めないところ。 */
export class CsvError extends Error {
  readonly line: number;

  constructor(line: number, message: string) {
    super(message);
    this.line = line;
  }
}

/** RFC 4180 の引用の規則で CSV を読む。空の行は、空の値 1 つの行になる。 */
export function parseCsv(text: string): CsvRow[] {
  // 改行の種類の違いが行の数え方に影響しないよう、先にそろえる。
  const source = text.replaceAll(/\r\n?/g, "\n");
  const rows: CsvRow[] = [];
  let position = 0;
  let line = 1;

  const quoted = (): string => {
    const start = line;
    let value = "";
    for (position += 1; ; position += 1) {
      const c = source[position];
      if (c === undefined) throw new CsvError(start, "二重引用符が閉じていません");
      if (c === '"') {
        position += 1;
        if (source[position] !== '"') break;
      } else if (c === "\n") line += 1;
      value += c;
    }
    const next = source[position];
    if (next !== undefined && next !== "," && next !== "\n") throw new CsvError(line, "閉じる二重引用符の後ろに余分な文字があります");
    return value;
  };
  const plain = (): string => {
    const start = position;
    while (position < source.length && source[position] !== "," && source[position] !== "\n") position += 1;
    return source.slice(start, position);
  };

  while (position < source.length) {
    const row: CsvRow = { line, values: [] };
    for (;;) {
      row.values.push(source[position] === '"' ? quoted() : plain());
      if (source[position] !== ",") break;
      position += 1;
    }
    // ここにあるのは改行か、ファイルの終わり。
    position += 1;
    line += 1;
    rows.push(row);
  }
  return rows;
}
