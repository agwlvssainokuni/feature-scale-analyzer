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

import type { AllocationMode } from "../allocation/allocate.ts";
import type { UnresolvedCall } from "../analysis/callGraph.ts";
import type { DeclarationLines } from "../analysis/declarationLines.ts";
import type { Feature } from "../definition/definition.ts";
import type { PlatformRule } from "../definition/platform.ts";
import type { OutputFormat } from "../output/results.ts";
import type { ProjectScan } from "../project/scan.ts";
import type { RouteCoverage } from "../reach/coverage.ts";
import type { EntryWarning } from "../reach/entrypoints.ts";
import type { Visit } from "../reach/reach.ts";
import type { MeasuredFile } from "../source/codebase.ts";

/** 計測と到達の結果。按分と出力に要るもののすべてで、ソースを読み直さずに使える。 */
export interface Measurement {
  /** 書いた順。 */
  features: readonly Pick<Feature, "featureId" | "description">[];
  platformRules: readonly PlatformRule[];
  /** 相対パスの順。 */
  files: readonly MeasuredFile[];
  declarations: readonly DeclarationLines[];
  visits: readonly Visit[];
  unresolved: readonly UnresolvedCall[];
  externalCalls: number;
  entryWarnings: readonly EntryWarning[];
  coverage: RouteCoverage;
  scan: Pick<ProjectScan, "globUses" | "followedConfigs" | "warnings">;
}

/** 1 回の実行の、按分と出力の決め方。 */
export interface RunSettings {
  startedAt: Date;
  /** 計測の結果を引き継いだ、元の実行の ID。ソースを読んだ実行なら null。 */
  sourceRunId: string | null;
  mode: AllocationMode;
  formats: readonly OutputFormat[];
}
