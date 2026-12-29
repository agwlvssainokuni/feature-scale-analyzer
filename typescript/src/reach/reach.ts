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
import type { CallEdge, CallGraph } from "../analysis/callGraph.ts";
import type { Passing } from "../analysis/callers.ts";
import { append, compareText, groupBy } from "../core/text.ts";
import type { FeatureEntries } from "./entrypoints.ts";

/** 機能ごとの到達の結果。 */
export interface Reach {
  /** 機能が到達した単位の数。 */
  unitCounts: ReadonlyMap<string, number>;
  /** 単位のシグネチャから、到達した機能（ID の順）へ。どの機能も到達しない単位は持たない。 */
  featuresByUnit: ReadonlyMap<string, readonly string[]>;
}

/**
 * 起点から呼び出しをたどり、機能ごとに到達する単位を求める。
 *
 * 流れてきた関数の値を呼ぶ辺（passedBy のある辺）は、その値を渡した側にも到達した機能だけがたどる。共通の部品が
 * 渡された関数を呼ぶとき、その部品を使うほかの画面へ到達が広がらないようにするため。
 * ただし、機能の外で渡された値（アプリの枠がコンテキストで配る関数など）は、機能の側から渡した側へたどれないので、
 * 条件なしでたどる。渡した側にも、直接受け取った側にも、どの機能も到達しないことを、機能の外とみなす。
 */
export function computeReach(entries: readonly FeatureEntries[], { edges, inlineFunctions }: CallGraph): Reach {
  const edgesFrom = groupBy(edges, (edge) => edge.caller);
  const anyFeature = new Set(entries.flatMap(({ signatures }) => [...walk(signatures, edgesFrom, () => false)]));
  const isOutside = ({ by, to }: Passing) => !anyFeature.has(by) && (to === undefined || !anyFeature.has(to));

  const unitCounts = new Map<string, number>();
  const featuresByUnit = new Map<string, string[]>();
  for (const { featureId, signatures } of [...entries].sort((a, b) => compareText(a.featureId, b.featureId))) {
    // 単位でない関数は通り道で、行を持たないので数えない。
    const units = [...walk(signatures, edgesFrom, isOutside)].filter((signature) => !inlineFunctions.has(signature));
    unitCounts.set(featureId, units.length);
    for (const unit of units) append(featuresByUnit, unit, featureId);
  }
  return { unitCounts, featuresByUnit };
}

/** 起点から届くもののすべて。isOpen は、渡した側に届かなくても使ってよい渡され方か。 */
function walk(start: ReadonlySet<string>, edgesFrom: ReadonlyMap<string, readonly CallEdge[]>, isOpen: (passing: Passing) => boolean): Set<string> {
  const reached = new Set(start);
  /** 渡した側にまだ届いていない辺の呼び出し先。渡した側に届いたときに使う。 */
  const waiting = new Map<string, string[]>();
  // 集合は回している間に足したものも回るので、足すだけで先へたどれる。
  for (const caller of reached) {
    for (const callee of waiting.get(caller) ?? []) reached.add(callee);
    for (const { callee, passedBy } of edgesFrom.get(caller) ?? []) {
      if (!passedBy || passedBy.some((p) => reached.has(p.by) || isOpen(p))) reached.add(callee);
      else for (const { by } of passedBy) append(waiting, by, callee);
    }
  }
  return reached;
}
