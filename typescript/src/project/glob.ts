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

/** 直し方の文で使う、除外の glob の呼び名。 */
export const EXCLUDES_NAME = "除外のパターン（定義の excludes と --exclude）";

export const GLOB_FIX =
  "対象ルートからの相対パス（/ 区切り）の glob を書いてください。使えるのは **（0 個以上のディレクトリ。段の全体として書く）・*（/ を含まない 0 文字以上）・?（/ 以外の 1 文字）です（例：e2e/**、src/**/testing/**、vite.config.ts）。";

/** glob の 1 つの段。DIRECTORIES は `**`（0 個以上の段）。 */
type Segment = RegExp | "DIRECTORIES";

/** glob の書き方の誤り。正しければ undefined。subject は、文の主語にする呼び名（「除外のパターン」など）。 */
export function globProblem(text: string, subject: string): string | undefined {
  if (text.trim() === "") return `${subject}が空です`;
  const unusable = /[[\]{}\\]/.exec(text)?.[0];
  if (unusable !== undefined) return `${subject}に使えない文字 ${unusable} があります：${text}`;
  if (text.startsWith("/")) return `${subject}が / で始まっています（対象ルートからの相対パスで書きます）：${text}`;
  for (const segment of text.split("/")) {
    if (segment === "") return `${subject}に空の段があります（// や末尾の / は書けません）：${text}`;
    if (segment === "." || segment === "..") return `${subject}に ./ や ../ の段があります：${text}`;
    if (segment !== "**" && segment.includes("**")) return `${subject}で ** が段の一部になっています（** は段の全体として書きます）：${text}`;
  }
  return undefined;
}

function compileSegment(segment: string): Segment {
  if (segment === "**") return "DIRECTORIES";
  const source = segment.replace(/[.+^$()|]/g, "\\$&").replaceAll("*", ".*").replaceAll("?", ".");
  return new RegExp(`^${source}$`, "su");
}

/** ファイルを選ぶ glob。書き方は globProblem で確かめてから作る。 */
export class Glob {
  readonly text: string;
  private readonly segments: readonly Segment[];

  constructor(text: string) {
    this.text = text;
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

/** 除外の glob を書いた場所。どちらに書いても、対象ルートからの相対パスに当てる。 */
export type ExcludeOrigin = "DEFINITION" | "OPTION";

/** 計測から外すファイルを選ぶ glob。 */
export class Exclude extends Glob {
  readonly origin: ExcludeOrigin;

  constructor(text: string, origin: ExcludeOrigin) {
    super(text);
    this.origin = origin;
  }
}

/** 除外の glob と、当たったファイルの数。 */
export interface ExcludeUse {
  glob: Exclude;
  matchedFiles: number;
}

/** 1 つのファイルにも当たらない glob の警告。 */
export function unusedGlobWarning(glob: Glob): string {
  return `除外のパターン ${visible(glob.text)} に当たるファイルがありません（綴りの誤りの疑いがあります。解析は続けます）`;
}
