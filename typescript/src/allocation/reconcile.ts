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
import { LINE_KINDS, addShares, isNothing, noShares } from "../core/amounts.ts";
import type { LineKind, LineShares } from "../core/amounts.ts";
import { Fraction } from "../core/fraction.ts";
import { BUCKETS } from "./allocate.ts";
import type { Allocation, Bucket } from "./allocate.ts";

/** 行き先の 1 つと、そこへ入った行。 */
export type Destination = { featureId: string; bucket: null; shares: LineShares } | { featureId: null; bucket: Bucket; shares: LineShares };

/** 四捨五入した表示の値の和が、全体総量と違う行の種類。 */
export interface RoundingGap {
  kind: LineKind;
  /** 表示の値の和（100 倍した整数）。 */
  shown: bigint;
  total: number;
  /** 全体総量 − 表示の値の和（100 倍した整数）。 */
  difference: bigint;
}

export interface Reconciliation {
  isBalanced: boolean;
  /** 機能（ID の順）、枠の順。 */
  destinations: Destination[];
  /** 行き先の合計。 */
  sum: LineShares;
  /** 全体総量 − 行き先の合計。 */
  difference: LineShares;
  roundingGaps: RoundingGap[];
}

/** 行き先の合計が全体総量と正確に一致するかを確かめる。許す誤差はない。 */
export function reconcile({ features, buckets, totals }: Allocation): Reconciliation {
  const destinations: Destination[] = [
    ...features.map(({ featureId, total }) => ({ featureId, bucket: null, shares: total })),
    ...BUCKETS.map((bucket) => ({ featureId: null, bucket, shares: buckets[bucket] })),
  ];
  const sum = noShares();
  for (const { shares } of destinations) addShares(sum, shares);
  const difference = noShares();
  for (const kind of LINE_KINDS) difference[kind] = Fraction.of(totals[kind]).minus(sum[kind]);

  const roundingGaps = LINE_KINDS.flatMap((kind): RoundingGap[] => {
    const shown = destinations.reduce((n, { shares }) => n + shares[kind].toHundredths(), 0n);
    const gap = BigInt(totals[kind]) * 100n - shown;
    return gap === 0n ? [] : [{ kind, shown, total: totals[kind], difference: gap }];
  });
  return { isBalanced: isNothing(difference), destinations, sum, difference, roundingGaps };
}
