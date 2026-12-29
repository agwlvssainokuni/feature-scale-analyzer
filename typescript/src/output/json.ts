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
import type { Reconciliation } from "../allocation/reconcile.ts";
import type { UnresolvedCall } from "../analysis/callGraph.ts";
import type { LineCounts, LineShares } from "../core/amounts.ts";

export const UNRESOLVED_FILE = "result/unresolved.json";
export const RECONCILIATION_FILE = "result/reconciliation.json";

function render(value: unknown): string {
  return `${JSON.stringify(value, null, 2)}\n`;
}

/** 未解決の呼び出しの全件。並びはレポートと同じ。 */
export function renderUnresolved(calls: readonly UnresolvedCall[]): string {
  return render(calls.map(({ reason, path, line, column, caller, expression }) => ({ reason, path, line, column, caller, expression })));
}

/** 総量の整合。按分した行の数は、正確な分数の文字列で書く。 */
export function renderReconciliation(runId: string, totals: LineCounts, reconciliation: Reconciliation): string {
  const exact = ({ code, comment, blank }: LineShares) => ({ code: code.toString(), comment: comment.toString(), blank: blank.toString() });
  return render({
    runId,
    status: reconciliation.isBalanced ? "OK" : "NG",
    grandTotals: { code: totals.code, comment: totals.comment, blank: totals.blank },
    sumOfTargets: reconciliation.destinations.map(({ featureId, bucket, shares }) => ({ target: bucket === null ? "FEATURE" : "BUCKET", featureId, bucket, ...exact(shares) })),
    diff: exact(reconciliation.difference),
    displayRoundingNotes: reconciliation.roundingGaps.map(({ kind, shown, total, difference }) => ({
      lineClass: kind.toUpperCase(),
      displayedSum: Number(shown) / 100,
      total,
      diff: Number(difference) / 100,
    })),
  });
}
