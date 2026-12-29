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

import { TOOL_VERSION } from "../core/version.ts";
import type { Candidate } from "./candidates.ts";

/** エントリポイント定義のひな形（YAML）。候補があれば、直さずに analyze に渡せる。 */
export function renderTemplate(candidates: readonly Candidate[]): string {
  const comments = [
    `fsa ${TOOL_VERSION} が出力したエントリポイント定義のひな形です。`,
    "機能 ID と説明は仮の値です。直し、同じ機能のルートを 1 つの機能にまとめてから使ってください。",
    "わざとどの機能にも入れないルート（* など）は、機能から外して、ignoredRoutes に並べてください。",
    ...(candidates.length === 0 ? ["候補がありませんでした。機能を手で書いてください。"] : []),
  ];
  const head = `${comments.map((line) => `# ${line}\n`).join("")}schemaVersion: "1.0"\n`;
  if (candidates.length === 0) return `${head}features: []\n`;
  // 値はどれも引用符で囲み、記号を含んでも 1 つの文字列として読めるようにする（JSON の文字列は、YAML でも同じ意味になる）。
  const features = candidates.map(
    ({ featureId, description, route }) => `  - featureId: ${JSON.stringify(featureId)}\n    description: ${JSON.stringify(description)}\n    entrypoints:\n      - route: ${JSON.stringify(route)}\n`,
  );
  return `${head}features:\n${features.join("")}`;
}
