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
/** 1 つの値として見せる長さの上限（コードポイント）。 */
export const VISIBLE_LENGTH = 200;

/** そのまま出すと表示を崩すか、別の文字に見せかけられる文字：制御文字、行と段落の区切り、文字の向きの制御。 */
const UNSAFE = /[\u0000-\u001f\u007f-\u009f\u2028\u2029\u061c\u200e\u200f\u202a-\u202e\u2066-\u2069]/gu;

/** 対象のソースや定義から来た値を、画面とレポートに出せる形にする。長すぎれば切り、危ない文字は `\uXXXX` と書く。 */
export function visible(value: string): string {
  const points = [...value];
  const head = points.length > VISIBLE_LENGTH ? points.slice(0, VISIBLE_LENGTH).join("") : value;
  const escaped = head.replace(UNSAFE, (c) => `\\u${c.charCodeAt(0).toString(16).toUpperCase().padStart(4, "0")}`);
  return points.length > VISIBLE_LENGTH ? `${escaped}…` : escaped;
}

/** 文字列の順。実行する環境の言語によらないよう、UTF-16 の符号の順で比べる。 */
export function compareText(a: string, b: string): number {
  if (a === b) return 0;
  return a < b ? -1 : 1;
}

/** 値を鍵ごとの並びに分ける。鍵の順は、最初に出てきた順。 */
export function groupBy<K, V>(values: Iterable<V>, keyOf: (value: V) => K): Map<K, V[]> {
  const groups = new Map<K, V[]>();
  for (const value of values) append(groups, keyOf(value), value);
  return groups;
}

/** 鍵ごとの並びの末尾に足す。 */
export function append<K, V>(groups: Map<K, V[]>, key: K, value: V): void {
  const group = groups.get(key);
  if (group) group.push(value);
  else groups.set(key, [value]);
}
