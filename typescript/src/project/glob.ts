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

/** 除外の glob を書いた場所。どちらに書いても、対象ルートからの相対パスに当てる。 */
export type GlobOrigin = "DEFINITION" | "OPTION";

/** 直し方の文で使う、除外の glob の呼び名。 */
export const EXCLUDES_NAME = "除外のパターン（定義の excludes と --exclude）";

export const GLOB_FIX =
  "対象ルートからの相対パス（/ 区切り）の glob を書いてください。使えるのは **（0 個以上のディレクトリ。段の全体として書く）・*（/ を含まない 0 文字以上）・?（/ 以外の 1 文字）です（例：e2e/**、src/**/testing/**、vite.config.ts）。";

/** glob の 1 つの段。DIRECTORIES は `**`（0 個以上の段）。 */
type Segment = RegExp | "DIRECTORIES";

/** glob の書き方の誤り。正しければ undefined。 */
export function globProblem(text: string): string | undefined {
  if (text.trim() === "") return "除外のパターンが空です";
  const unusable = /[[\]{}\\]/.exec(text)?.[0];
  if (unusable !== undefined) return `除外のパターンに使えない文字 ${unusable} があります：${text}`;
  if (text.startsWith("/")) return `除外のパターンが / で始まっています（対象ルートからの相対パスで書きます）：${text}`;
  for (const segment of text.split("/")) {
    if (segment === "") return `除外のパターンに空の段があります（// や末尾の / は書けません）：${text}`;
    if (segment === "." || segment === "..") return `除外のパターンに ./ や ../ の段があります：${text}`;
    if (segment !== "**" && segment.includes("**")) return `除外のパターンで ** が段の一部になっています（** は段の全体として書きます）：${text}`;
  }
  return undefined;
}

function compileSegment(segment: string): Segment {
  if (segment === "**") return "DIRECTORIES";
  const source = segment.replace(/[.+^$()|]/g, "\\$&").replaceAll("*", ".*").replaceAll("?", ".");
  return new RegExp(`^${source}$`, "su");
}

/** 計測から外すファイルを選ぶ glob。書き方は globProblem で確かめてから作る。 */
export class Glob {
  readonly text: string;
  readonly origin: GlobOrigin;
  private readonly segments: readonly Segment[];

  constructor(text: string, origin: GlobOrigin) {
    this.text = text;
    this.origin = origin;
    this.segments = text.split("/").map(compileSegment);
  }

  /** 相対パスの全体に当たるか。大文字と小文字は区別する。 */
  matches(relativePath: string): boolean {
    const names = relativePath.split("/");
    // ここまでの段が当たったときに、次に見る名前の位置。`**` がいくつあっても、位置の集合を 1 度なめるだけで済む。
    let positions = new Set([0]);
    for (const segment of this.segments) {
      const next = new Set<number>();
      if (segment === "DIRECTORIES") {
        for (let i = Math.min(...positions); i <= names.length; i++) next.add(i);
      } else {
        for (const i of positions) if (i < names.length && segment.test(names[i]!)) next.add(i + 1);
      }
      if (next.size === 0) return false;
      positions = next;
    }
    return positions.has(names.length);
  }
}

/** glob と、当たったファイルの数。 */
export interface GlobUse {
  glob: Glob;
  matchedFiles: number;
}

/** 1 つのファイルにも当たらない glob の警告。 */
export function unusedGlobWarning(glob: Glob): string {
  return `除外のパターン ${visible(glob.text)} に当たるファイルがありません（綴りの誤りの疑いがあります。解析は続けます）`;
}
