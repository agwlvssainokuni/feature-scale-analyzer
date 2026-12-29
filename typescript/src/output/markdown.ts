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
import { visible } from "../core/text.ts";

type Cell = string | number;

/** 表の列。数の列は右にそろえる。 */
interface Column {
  title: string;
  isNumber: boolean;
}

/** 文字の列。 */
export function text(title: string): Column {
  return { title, isNumber: false };
}

/** 数の列。 */
export function number(title: string): Column {
  return { title, isNumber: true };
}

/** Markdown の文書を、上から順に書く。段落・見出し・表・箇条書きの間は 1 行空ける。 */
export class MarkdownWriter {
  private readonly blocks: string[] = [];

  heading(level: number, title: string): void {
    this.blocks.push(`${"#".repeat(level)} ${title}`);
  }

  paragraph(line: string): void {
    this.blocks.push(line);
  }

  list(items: readonly (string | readonly string[])[]): void {
    // 並びの中の並びは、直前の項目の下に字下げして書く。
    this.blocks.push(items.flatMap((item) => (typeof item === "string" ? [`- ${item}`] : item.map((inner) => `  - ${inner}`))).join("\n"));
  }

  /** 表。文字のセルは、中の値が表を崩さない形に変える。 */
  table(columns: readonly Column[], rows: Iterable<readonly Cell[]>): void {
    const line = (cells: readonly Cell[]) => `| ${cells.join(" | ")} |`;
    this.blocks.push(
      [
        line(columns.map((c) => c.title)),
        line(columns.map((c) => (c.isNumber ? "---:" : "---"))),
        ...[...rows].map((cells) => line(cells.map((cell) => (typeof cell === "string" ? escapeCell(cell) : cell)))),
      ].join("\n"),
    );
  }

  toString(): string {
    return `${this.blocks.join("\n\n")}\n`;
  }
}

/** セルの中の `|` を、列の区切りと読まれないようにする。前にある `\` も、`|` の打ち消しと混ざらないよう重ねる。 */
function escapeCell(value: string): string {
  return visible(value).replace(/(\\*)\|/g, "$1$1\\|");
}

/** コードの範囲。値の中のバッククォートの並びより長い並びで囲む（範囲の中では `\` の打ち消しが効かないため）。 */
export function codeSpan(value: string): string {
  const shown = visible(value);
  const longest = Math.max(0, ...(shown.match(/`+/g) ?? []).map((run) => run.length));
  const fence = "`".repeat(longest + 1);
  return longest === 0 ? `${fence}${shown}${fence}` : `${fence} ${shown} ${fence}`;
}
