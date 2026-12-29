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
import { buildCallGraph } from "../analysis/callGraph.ts";
import type { CallGraph } from "../analysis/callGraph.ts";
import { Callers } from "../analysis/callers.ts";
import { collectDeclarationLines } from "../analysis/declarationLines.ts";
import type { DeclarationLines } from "../analysis/declarationLines.ts";
import { DeclaredCallees } from "../analysis/declared.ts";
import { readRoutes } from "../analysis/routes.ts";
import type { Route } from "../analysis/routes.ts";
import { Compiler } from "../compiler/compiler.ts";
import { readAll } from "../core/problems.ts";
import { loadDefinition } from "../definition/definition.ts";
import type { Definition } from "../definition/definition.ts";
import { loadPlatformRules } from "../definition/platform.ts";
import type { PlatformRule } from "../definition/platform.ts";
import type { Environment } from "../environment.ts";
import type { AnalyzeOptions } from "../options.ts";
import { createRunDirectory } from "../output/runDirectory.ts";
import type { RunDirectory } from "../output/runDirectory.ts";
import type { Exclude } from "../project/glob.ts";
import { scanProject } from "../project/scan.ts";
import type { ProjectScan } from "../project/scan.ts";
import { checkCoverage } from "../reach/coverage.ts";
import { rejectExcludedEntrypoints, resolveEntrypoints } from "../reach/entrypoints.ts";
import { computeReach } from "../reach/reach.ts";
import { Codebase } from "../source/codebase.ts";
import type { MeasuredFile } from "../source/codebase.ts";
import { publish } from "./publish.ts";
import { warnAboutEntries, warnAboutRoutes, warnAboutScan } from "./warnings.ts";

/** 計測の結果と、呼び出しをたどるのに使うもの。コンパイラを閉じた後も使える。 */
interface Inspection {
  scan: ProjectScan;
  files: readonly MeasuredFile[];
  routes: Route[];
  graph: CallGraph;
  declarations: DeclarationLines[];
}

/**
 * 規模を計測して結果を書き、総量が整合したかを返す。
 * 入力の誤りは、出力先に何も作らず、標準出力にも何も書かないうちに確かめる。
 * onCreate は、実行のディレクトリを作ったときに呼ぶ（途中で失敗したときに、その場所を知らせるため）。
 */
export function analyze(options: AnalyzeOptions, env: Environment, onCreate: (directory: RunDirectory) => void): boolean {
  const startedAt = env.now();
  const { entrypoints, platform } = options;
  const [definition, platformRules] = readAll<[Definition, PlatformRule[]]>(
    () => loadDefinition(path.resolve(env.cwd, entrypoints), entrypoints),
    () => (platform === undefined ? [] : loadPlatformRules(path.resolve(env.cwd, platform), platform)),
  );
  const { scan, files, routes, graph, declarations } = inspect(definition, options, env);

  const signatures = new Set(files.flatMap((f) => f.units).map((u) => u.signature));
  const { entries, warnings: entryWarnings } = resolveEntrypoints(definition.features, routes, signatures);
  const visits = computeReach(entries, graph);
  const coverage = checkCoverage(definition, routes);
  const directory = createRunDirectory(path.resolve(env.cwd, options.outputDir), options.outputDir, startedAt, env.randomBytes);
  onCreate(directory);
  warnAboutEntries(entryWarnings, env);
  warnAboutRoutes(coverage, env);
  env.stdout(`到達解析が終わりました（機能 ${definition.features.length} 件、呼び出し箇所 ${graph.edges.length} 件）\n`);

  return publish(
    directory,
    { startedAt, sourceRunId: null, mode: options.allocation, formats: options.formats },
    { features: definition.features, platformRules, files, declarations, visits, unresolved: graph.unresolved, externalCalls: graph.externalCalls, entryWarnings, coverage, scan },
    env,
  );
}

/** コンパイラを使うところ。対象のファイルを計測し、ルートと呼び出しを読む。 */
function inspect(definition: Definition, options: AnalyzeOptions, env: Environment): Inspection {
  const { features } = definition;
  const compiler = new Compiler();
  try {
    const excludes = mergeGlobs(definition.excludes, options.excludes);
    const scan = scanProject(compiler, path.resolve(env.cwd, options.projectRoot), excludes);
    warnAboutScan(scan, env);
    const excluded = new Set(scan.excluded.map((f) => f.relativePath));
    // unit の起点は、ソースを読む前に確かめられる。
    rejectExcludedEntrypoints(features, [], excluded, options.entrypoints);

    const codebase = new Codebase(compiler, scan);
    const declared = new DeclaredCallees(codebase);
    const { routes, elements } = readRoutes(codebase, declared);
    rejectExcludedEntrypoints(features, routes, excluded, options.entrypoints);
    const { files } = codebase;
    const unitCount = files.reduce((n, f) => n + f.units.length, 0);
    env.stdout(`規模計測が終わりました（ファイル ${files.length} 件、単位 ${unitCount} 件${excludes.length > 0 ? `、除外 ${excluded.size} 件` : ""}）\n`);

    const callers = new Callers(codebase, declared);
    const graph = buildCallGraph(codebase, declared, callers, elements);
    const declarations = collectDeclarationLines(codebase, () => callers.names);
    return { scan, files, routes, graph, declarations };
  } finally {
    compiler.close();
  }
}

/** 定義と引数の glob を合わせる。同じ glob は、先に書いたものだけを残す。 */
function mergeGlobs(...lists: readonly (readonly Exclude[])[]): Exclude[] {
  const merged = new Map<string, Exclude>();
  for (const glob of lists.flat()) if (!merged.has(glob.text)) merged.set(glob.text, glob);
  return [...merged.values()];
}
