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

import { reconcile } from "../allocation/reconcile.ts";
import type { Environment } from "../environment.ts";
import type { Measurement, RunSettings } from "../measurement/measurement.ts";
import { renderIntermediate } from "../measurement/save.ts";
import { renderReport } from "../output/report.ts";
import { RECONCILIATION_FILE, UNRESOLVED_FILE, renderReconciliation, renderResults, renderUnresolved } from "../output/results.ts";
import { writeResult } from "../output/runDirectory.ts";
import type { RunDirectory } from "../output/runDirectory.ts";
import { warnAboutPlatform } from "./warnings.ts";

/** 計測の結果を保存し、行を機能に割り振って結果を書く。総量が整合したかを返す。 */
export function publish(directory: RunDirectory, settings: RunSettings, measurement: Measurement, env: Environment): boolean {
  const { runId } = directory;
  const { mode, formats } = settings;
  const { features, files, declarations, visits, platformRules, unresolved } = measurement;
  // 按分より先に書く。後で失敗しても、report でやり直せる。
  for (const { name, content } of renderIntermediate(runId, settings, measurement)) writeResult(directory, name, content);

  const allocation = env.allocate({ mode, featureIds: features.map((f) => f.featureId), files, declarations, visits, platformRules });
  warnAboutPlatform(allocation.platform, env);
  const reconciliation = reconcile(allocation);
  const { files: results, csvGuarded } = renderResults(runId, allocation, reconciliation, formats);
  for (const { name, content } of results) writeResult(directory, name, content);
  if (formats.includes("md")) writeResult(directory, "report.md", renderReport({ runId, settings, measurement, allocation, reconciliation, csvGuarded }));
  writeResult(directory, UNRESOLVED_FILE, renderUnresolved(unresolved));
  // 最後に書く。これがあれば、結果がすべて書けている。
  writeResult(directory, RECONCILIATION_FILE, renderReconciliation(runId, allocation, reconciliation));

  const { isBalanced, difference } = reconciliation;
  env.stdout(`按分と出力が終わりました（総量の整合 ${isBalanced ? "OK" : "NG"}）\n`);
  const status = isBalanced ? "OK" : `NG（差 code ${difference.code}、comment ${difference.comment}、blank ${difference.blank}）`;
  const failures = files.filter((f) => f.failure !== undefined).length;
  env.stdout(`要約：総量の整合 ${status}、未解決の呼び出し ${unresolved.length} 件、解析不可のファイル ${failures} 件、出力先 ${directory.path}\n`);
  return isBalanced;
}
