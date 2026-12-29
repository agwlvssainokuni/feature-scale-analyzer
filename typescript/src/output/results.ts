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

import { BUCKETS } from "../allocation/allocate.ts";
import type { Allocation, FeatureScale, Share } from "../allocation/allocate.ts";
import type { Reconciliation } from "../allocation/reconcile.ts";
import type { UnresolvedCall } from "../analysis/callGraph.ts";
import type { LineShares } from "../core/amounts.ts";
import { renderCsv, renderJson, renderJsonLines } from "./table.ts";
import type { Row } from "./table.ts";

export const UNRESOLVED_FILE = "result/unresolved.json";
export const RECONCILIATION_FILE = "result/reconciliation.json";

/** 選べる出力の形式。md は report.md、ほかは計測の結果のデータ。 */
export const OUTPUT_FORMATS = ["jsonl", "json", "csv", "md"] as const;
export type OutputFormat = (typeof OUTPUT_FORMATS)[number];

export interface ResultFile {
  name: string;
  content: string;
}

/** 計測の結果のデータを、選んだ形式のファイルにする。csvGuarded は、CSV で式と読まれないようにした値があったか。 */
export function renderResults(runId: string, allocation: Allocation, reconciliation: Reconciliation, formats: readonly OutputFormat[]): { files: ResultFile[]; csvGuarded: boolean } {
  const tables = {
    features: allocation.features.map((feature) => featureRow(runId, allocation, feature)),
    buckets: BUCKETS.map((bucket): Row => ({ ...common(runId, allocation), bucket, ...exact(allocation.buckets[bucket]), ...displayed(allocation.buckets[bucket]) })),
    shares: allocation.shares.map((share) => shareRow(runId, share)),
  };
  const files: ResultFile[] = [];
  let csvGuarded = false;
  for (const [name, rows] of Object.entries(tables)) {
    if (formats.includes("jsonl")) files.push({ name: `result/${name}.jsonl`, content: renderJsonLines(rows) });
    if (formats.includes("csv")) {
      const { text, guarded } = renderCsv(CSV_COLUMNS[name as keyof typeof tables], rows);
      files.push({ name: `result/${name}.csv`, content: text });
      csvGuarded ||= guarded;
    }
  }
  if (formats.includes("json")) {
    files.push({ name: "result/result.json", content: renderJson({ ...common(runId, allocation), ...tables, reconciliation: reconciliationOf(runId, allocation, reconciliation) }) });
  }
  return { files, csvGuarded };
}

const LINES = ["code", "comment", "blank"];
const DISPLAYED = ["codeDisplay", "commentDisplay", "blankDisplay"];

/** CSV の列。機能ごとの comment と blank の内訳は、列が多くなるので載せない。 */
const CSV_COLUMNS = {
  features: ["runId", "allocationMode", "featureId", ...LINES, ...DISPLAYED, "directCode", "allocatedCode", "implicitCode", "reachedUnitCount"],
  buckets: ["runId", "allocationMode", "bucket", ...LINES, ...DISPLAYED],
  shares: ["runId", "target", "featureId", "bucket", "signature", "relativePath", "shareKind", "matchedRuleId", ...LINES, "lineScope"],
};

function common(runId: string, { mode }: Allocation): Row {
  return { runId, allocationMode: mode };
}

function exact({ code, comment, blank }: LineShares): Row {
  return { code, comment, blank };
}

/** 小数第 2 位で四捨五入した、見せるための数。 */
function displayed({ code, comment, blank }: LineShares): Row {
  return { codeDisplay: Number(code.toDisplay()), commentDisplay: Number(comment.toDisplay()), blankDisplay: Number(blank.toDisplay()) };
}

function featureRow(runId: string, allocation: Allocation, { featureId, total, byKind: { DIRECT, ALLOCATED, IMPLICIT }, reachedUnits }: FeatureScale): Row {
  return {
    ...common(runId, allocation),
    featureId,
    ...exact(total),
    ...displayed(total),
    directCode: DIRECT.code,
    allocatedCode: ALLOCATED.code,
    implicitCode: IMPLICIT.code,
    reachedUnitCount: reachedUnits,
    directComment: DIRECT.comment,
    directBlank: DIRECT.blank,
    allocatedComment: ALLOCATED.comment,
    allocatedBlank: ALLOCATED.blank,
    implicitComment: IMPLICIT.comment,
    implicitBlank: IMPLICIT.blank,
  };
}

function shareRow(runId: string, { featureId, bucket, signature, relativePath, kind, ruleId, lines, scope }: Share): Row {
  return { runId, target: bucket === null ? "FEATURE" : "BUCKET", featureId, bucket, signature, relativePath, shareKind: kind, matchedRuleId: ruleId, ...exact(lines), lineScope: scope };
}

/** 未解決の呼び出しの全件。並びはレポートと同じ。 */
export function renderUnresolved(calls: readonly UnresolvedCall[]): string {
  return renderJson(calls.map(unresolvedRow));
}

export function unresolvedRow({ reason, path, line, column, caller, expression }: UnresolvedCall): Row {
  return { reason, path, line, column, caller, expression };
}

export function renderReconciliation(runId: string, allocation: Allocation, reconciliation: Reconciliation): string {
  return renderJson(reconciliationOf(runId, allocation, reconciliation));
}

function reconciliationOf(runId: string, { totals: { code, comment, blank } }: Allocation, { isBalanced, destinations, difference, roundingGaps }: Reconciliation): Row {
  return {
    runId,
    status: isBalanced ? "OK" : "NG",
    grandTotals: { code, comment, blank },
    sumOfTargets: destinations.map(({ featureId, bucket, shares }) => ({ target: bucket === null ? "FEATURE" : "BUCKET", featureId, bucket, ...exact(shares) })),
    diff: exact(difference),
    displayRoundingNotes: roundingGaps.map(({ kind, shown, total, difference: gap }) => ({
      lineClass: kind.toUpperCase(),
      displayedSum: Number(shown) / 100,
      total,
      diff: Number(gap) / 100,
    })),
  };
}
