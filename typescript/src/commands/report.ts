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

import path from "node:path";
import { readAll } from "../core/problems.ts";
import { visible } from "../core/text.ts";
import { loadPlatformRules } from "../definition/platform.ts";
import type { PlatformRule } from "../definition/platform.ts";
import type { Environment } from "../environment.ts";
import { loadRun } from "../measurement/load.ts";
import type { SavedRun } from "../measurement/load.ts";
import type { ReportOptions } from "../options.ts";
import { createRunDirectory } from "../output/runDirectory.ts";
import type { RunDirectory } from "../output/runDirectory.ts";
import { publish } from "./publish.ts";

/**
 * 保存してある実行の、按分と出力だけをやり直し、総量が整合したかを返す。元の実行は変えない。
 * 引数に書かなかったものは、元の実行のものを使う。
 */
export function report({ runDir, platform, outputDir, formats, allocation }: ReportOptions, env: Environment, onCreate: (directory: RunDirectory) => void): boolean {
  const startedAt = env.now();
  const source = path.resolve(env.cwd, runDir);
  const [saved, rules] = readAll<[SavedRun, PlatformRule[] | undefined]>(
    () => loadRun(source, runDir),
    () => (platform === undefined ? undefined : loadPlatformRules(path.resolve(env.cwd, platform), platform)),
  );
  const { runId: sourceRunId, measurement } = saved;
  const output = outputDir ?? path.dirname(source);
  const directory = createRunDirectory(path.resolve(env.cwd, output), output, startedAt, env.randomBytes);
  onCreate(directory);
  const { files, features } = measurement;
  env.stdout(`元の実行を読みました（${visible(sourceRunId)}、ファイル ${files.length} 件、単位 ${files.reduce((n, f) => n + f.units.length, 0)} 件、機能 ${features.length} 件）\n`);
  const settings = { startedAt, sourceRunId, mode: allocation ?? saved.mode, formats: formats ?? saved.formats };
  return publish(directory, settings, { ...measurement, platformRules: rules ?? measurement.platformRules }, env);
}
