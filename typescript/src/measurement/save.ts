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

import { compareText } from "../core/text.ts";
import { TOOL_VERSION } from "../core/version.ts";
import { unresolvedRow } from "../output/results.ts";
import type { ResultFile } from "../output/results.ts";
import { formatTime } from "../output/runDirectory.ts";
import { renderJson, renderJsonLines } from "../output/table.ts";
import type { Row } from "../output/table.ts";
import type { Measurement, RunSettings } from "./measurement.ts";

/** 中間データの形の版。読めない形に変えたら上げる。 */
export const SCHEMA_VERSION = "1.0";

/** 中間データのファイル。 */
export const INTERMEDIATE = {
  run: "intermediate/run.json",
  files: "intermediate/files.jsonl",
  units: "intermediate/units.jsonl",
  declarations: "intermediate/declarations.jsonl",
  reach: "intermediate/reach.jsonl",
  unresolved: "intermediate/unresolved.jsonl",
} as const;

/** 計測の結果を、report で読み直せるファイルにする。最後の run.json があれば、すべて書けている。 */
export function renderIntermediate(runId: string, { startedAt, sourceRunId, mode, formats }: RunSettings, measurement: Measurement): ResultFile[] {
  const { features, platformRules, files, declarations, visits, unresolved, externalCalls, entryWarnings, coverage, scan } = measurement;
  const table = (name: string, rows: readonly Row[]): ResultFile => ({ name, content: renderJsonLines(rows.map((row) => ({ runId, ...row }))) });
  return [
    table(
      INTERMEDIATE.files,
      files.map(({ relativePath, failure, totals, outside, unattributed }) => ({ relativePath, parseFailureReason: failure ?? null, totals, outsideUnit: outside, unattributed })),
    ),
    table(
      INTERMEDIATE.units,
      files.flatMap(({ relativePath, units }) => units.map(({ signature, lines }) => ({ signature, relativePath, lines }))),
    ),
    table(
      INTERMEDIATE.declarations,
      declarations.map(({ relativePath, name, lines, usedBy }) => ({ relativePath, name, lines, usedBy: [...usedBy].sort(compareText) })),
    ),
    table(
      INTERMEDIATE.reach,
      visits.map(({ featureId, signature, isEntrypoint, callCount }) => ({ featureId, signature, isEntrypoint, callCount })),
    ),
    table(INTERMEDIATE.unresolved, unresolved.map(unresolvedRow)),
    {
      name: INTERMEDIATE.run,
      content: renderJson({
        schemaVersion: SCHEMA_VERSION,
        toolVersion: TOOL_VERSION,
        runId,
        sourceRunId,
        startedAt: formatTime(startedAt),
        allocationMode: mode,
        formats,
        features: features.map(({ featureId, description }) => ({ featureId, description: description ?? null })),
        platformRules: platformRules.map(({ ruleId, kind, pattern }) => ({ ruleId, kind, pattern })),
        externalCalls,
        entryWarnings: entryWarnings.map(({ featureId, reason, text, tag }) => ({ featureId, reason, text, tag: tag ?? null })),
        routes: {
          routeCount: coverage.routeCount,
          unassigned: coverage.unassigned.map(({ path, relativePath, line, screens }) => ({ path, relativePath, line, screens })),
          ignored: coverage.ignored.map(({ path, isKnown }) => ({ path, isKnown })),
        },
        excludes: scan.globUses.map(({ glob, matchedFiles }) => ({ pattern: glob.text, origin: glob.origin, matchedFiles })),
        followedConfigs: scan.followedConfigs.map(({ relativePath, targetCount }) => ({ relativePath, targetCount })),
        configWarnings: scan.warnings,
      }),
    },
  ];
}
