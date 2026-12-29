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
import { Fraction } from "./fraction.ts";

/** 行の種類。並びは、出力の並びでもある。 */
export const LINE_KINDS = ["code", "comment", "blank"] as const;
export type LineKind = (typeof LINE_KINDS)[number];

/** 種類ごとの行の数。 */
export type LineCounts = Record<LineKind, number>;

/** 種類ごとの、按分した行の数。 */
export type LineShares = Record<LineKind, Fraction>;

export function noLines(): LineCounts {
  return { code: 0, comment: 0, blank: 0 };
}

export function noShares(): LineShares {
  return { code: Fraction.ZERO, comment: Fraction.ZERO, blank: Fraction.ZERO };
}

/** 行の数を、種類ごとに足し込む。 */
export function addLines(target: LineCounts, lines: LineCounts): void {
  for (const kind of LINE_KINDS) target[kind] += lines[kind];
}

export function addShares(target: LineShares, shares: LineShares): void {
  for (const kind of LINE_KINDS) target[kind] = target[kind].plus(shares[kind]);
}

/** 行の数のうち、portion の割合の分。 */
export function shareOf(lines: LineCounts, portion: Fraction = Fraction.ONE): LineShares {
  const of = (count: number) => Fraction.of(count).times(portion);
  return { code: of(lines.code), comment: of(lines.comment), blank: of(lines.blank) };
}

export function isNothing(shares: LineShares): boolean {
  return LINE_KINDS.every((kind) => shares[kind].isZero());
}
