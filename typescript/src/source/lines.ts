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
import * as ts from "../compiler/ts.ts";
import { LINE_KINDS, noLines } from "../core/amounts.ts";
import type { LineCounts, LineKind } from "../core/amounts.ts";

/** バイト列を UTF-8 で読む。先頭の BOM は除き、読めないバイトは U+FFFD にする。 */
export function decode(bytes: Uint8Array): string {
  return new TextDecoder("utf-8").decode(bytes);
}

/** ファイルの物理行と、その種類。行は LF・CRLF・CR で区切り、番号は 1 から数える。 */
export class LineTable {
  /** 行ごとの種類（先頭が 1 行目）。 */
  readonly kinds: readonly LineKind[];
  /** 行ごとの始まりの位置。 */
  private readonly starts: readonly number[];

  constructor(sourceFile: ts.SourceFile) {
    const { text } = sourceFile;
    // 位置をずらさずにコメントだけを空白にした本文。空白でない文字が残る行が code になる。
    const code = blankOut(text, commentRanges(sourceFile));
    const starts: number[] = [];
    const kinds: LineKind[] = [];
    const add = (start: number, end: number): void => {
      starts.push(start);
      kinds.push(/\S/u.test(code.slice(start, end)) ? "code" : /\S/u.test(text.slice(start, end)) ? "comment" : "blank");
    };
    let start = 0;
    for (const lineBreak of text.matchAll(/\r\n|\r|\n/g)) {
      add(start, lineBreak.index);
      start = lineBreak.index + lineBreak[0].length;
    }
    // 改行で終わるファイルの、最後の改行の後は行に数えない。
    if (start < text.length) add(start, text.length);
    this.starts = starts;
    this.kinds = kinds;
  }

  get totals(): LineCounts {
    const totals = noLines();
    for (const kind of this.kinds) totals[kind] += 1;
    return totals;
  }

  /** 位置のある行。 */
  lineAt(position: number): number {
    let low = 0;
    let high = this.starts.length;
    // starts[low] <= position < starts[high] を保って、間を狭める。
    while (high - low > 1) {
      const middle = (low + high) >> 1;
      if (this.starts[middle]! <= position) low = middle;
      else high = middle;
    }
    return low + 1;
  }

  /** 位置の行と列（どちらも 1 始まり。列は UTF-16 の符号の数）。 */
  placeAt(position: number): { line: number; column: number } {
    const line = this.lineAt(position);
    return { line, column: position - (this.starts[line - 1] ?? 0) + 1 };
  }
}

type Range = readonly [start: number, end: number];

/**
 * すべてのコメントの範囲（位置の順）。コメントは字句と字句の間にだけ現れるので、字句ごとにその前を調べる。
 * JSX のテキストは空白もコメントも持たない（`//` も文字のまま）ので、調べない。
 */
function commentRanges(sourceFile: ts.SourceFile): Range[] {
  const ranges = new Map<number, number>();
  const collect = (start: number, end: number): void => {
    ranges.set(start, end);
  };
  forEachToken(sourceFile, sourceFile, (token) => {
    if (token.kind === ts.SyntaxKind.JsxText) return;
    // 前の字句と同じ行にあるものと、次の行からのものは、別々に調べる。
    ts.forEachTrailingCommentRange(sourceFile.text, token.pos, collect);
    ts.forEachLeadingCommentRange(sourceFile.text, token.pos, collect);
  });
  return [...ranges].sort(([a], [b]) => a - b);
}

function blankOut(text: string, ranges: readonly Range[]): string {
  let out = "";
  let position = 0;
  for (const [start, end] of ranges) {
    out += text.slice(position, start) + " ".repeat(end - start);
    position = end;
  }
  return out + text.slice(position);
}

/** 節の字句を、書いた順に訪ねる。JSDoc はコメントなので、構文木に節があっても字句に数えない。 */
export function forEachToken(node: ts.Node, sourceFile: ts.SourceFile, visit: (token: ts.Node) => void): void {
  const children = node.getChildren(sourceFile).filter(({ kind }) => kind < ts.SyntaxKind.FirstJSDocNode || kind > ts.SyntaxKind.LastJSDocNode);
  if (children.length === 0) visit(node);
  else for (const child of children) forEachToken(child, sourceFile, visit);
}

/** 行の持ち主になる範囲（位置）。 */
export interface Span {
  start: number;
  end: number;
}

export interface Attribution<T extends Span> {
  /** 範囲ごとの行。 */
  owned: Map<T, LineCounts>;
  /** どの範囲にも入らないコードの行と、それに続くとみなす行。 */
  outside: LineCounts;
  /** 後ろにコードのない、コメントと空行。 */
  unattributed: LineCounts;
}

/**
 * すべての行を、範囲・範囲の外・未帰属のどれか 1 つに振り分ける。
 * 1 行に複数の範囲があれば、先に始まるものに入れる。範囲の外のコメントと空行は、次に来るコードの前書きとみなす。
 */
export function attributeLines<T extends Span>(table: LineTable, spans: readonly T[]): Attribution<T> {
  const owned = new Map(spans.map((span) => [span, noLines()]));
  const outside = noLines();
  const unattributed = noLines();
  const owners = new Map<number, LineCounts>();
  for (const span of spans.toSorted((a, b) => a.start - b.start)) {
    const last = table.lineAt(Math.max(span.start, span.end - 1));
    for (let line = table.lineAt(span.start); line <= last; line++) if (!owners.has(line)) owners.set(line, owned.get(span)!);
  }
  let following = unattributed;
  for (let line = table.kinds.length; line >= 1; line--) {
    const kind = table.kinds[line - 1]!;
    const owner = owners.get(line);
    if (owner || kind === "code") following = owner ?? outside;
    following[kind] += 1;
  }
  return { owned, outside, unattributed };
}

/** 振り分けた行の合計が、ファイルの行と一致するか。 */
export function isComplete(table: LineTable, { owned, outside, unattributed }: Attribution<Span>): boolean {
  const parts = [...owned.values(), outside, unattributed];
  const { totals } = table;
  return LINE_KINDS.every((kind) => parts.reduce((sum, part) => sum + part[kind], 0) === totals[kind]);
}
