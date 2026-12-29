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
import { visible } from "./text.ts";

/** 利用者の入力（引数・定義・対象のプロジェクト）にある問題の 1 件。 */
export interface Problem {
  /** 何が悪いか。 */
  reason: string;
  file?: string | undefined;
  /** 1 始まり。 */
  line?: number | undefined;
  /** 引数の名前や、定義の中の場所（`features[0].featureId` など）。 */
  item?: string | undefined;
  /** 直し方。 */
  fix: string;
}

/** 入力の誤り。同じ段で見つかった問題をまとめて持つ。 */
export class InputError extends Error {
  readonly problems: readonly Problem[];

  constructor(problems: readonly Problem[]) {
    super(problems.map((p) => p.reason).join("\n"));
    this.name = "InputError";
    this.problems = problems;
  }
}

/** 互いに関わりのない入力をすべて読む。誤りがあれば、合わせて投げる。 */
export function readAll<T extends readonly unknown[]>(...readers: { [K in keyof T]: () => T[K] }): T {
  const problems: Problem[] = [];
  const values = readers.map((read) => {
    try {
      return read();
    } catch (e) {
      if (!(e instanceof InputError)) throw e;
      problems.push(...e.problems);
      return undefined;
    }
  });
  if (problems.length > 0) throw new InputError(problems);
  return values as unknown as T;
}

/** ツールの内部で成り立つはずのことが崩れている。 */
export class InternalError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "InternalError";
  }
}

/** 1 度に見せる問題の数。残りは件数だけを知らせる。 */
export const SHOWN_PROBLEMS = 20;

export function describeProblems(problems: readonly Problem[]): string {
  const blocks = problems.slice(0, SHOWN_PROBLEMS).map((p) => {
    const details: [string, string | undefined][] = [
      ["ファイル", p.file],
      ["行", p.line?.toString()],
      ["項目", p.item],
      ["直し方", p.fix],
    ];
    const shown = details.filter(([, value]) => value !== undefined).map(([label, value]) => `  ${label}：${visible(value!)}\n`);
    return `入力の誤り：${visible(p.reason)}\n${shown.join("")}`;
  });
  const rest = problems.length - blocks.length;
  if (rest > 0) blocks.push(`ほかに ${rest} 件の入力の誤りがあります（最初の ${blocks.length} 件を表示しました）。\n`);
  return blocks.join("");
}

/** 誤りの種類の名前（読めないファイルの理由などに使う）。 */
export function errorName(e: unknown): string {
  if (!(e instanceof Error)) return "Error";
  return (e as Error & { code?: string }).code ?? e.name;
}
