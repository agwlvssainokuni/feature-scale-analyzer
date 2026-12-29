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
import type { allocate } from "./allocation/allocate.ts";
import { unusedRuleWarning } from "./allocation/platform.ts";
import type { PlatformUse } from "./allocation/platform.ts";
import { reconcile } from "./allocation/reconcile.ts";
import { buildCallGraph } from "./analysis/callGraph.ts";
import type { CallGraph } from "./analysis/callGraph.ts";
import { Callers } from "./analysis/callers.ts";
import { collectDeclarationLines } from "./analysis/declarationLines.ts";
import type { DeclarationLines } from "./analysis/declarationLines.ts";
import { DeclaredCallees } from "./analysis/declared.ts";
import { readRoutes } from "./analysis/routes.ts";
import type { Route } from "./analysis/routes.ts";
import { Compiler } from "./compiler/compiler.ts";
import { readAll } from "./core/problems.ts";
import { visible } from "./core/text.ts";
import { loadDefinition } from "./definition/definition.ts";
import type { Definition } from "./definition/definition.ts";
import { loadPlatformRules } from "./definition/platform.ts";
import type { PlatformRule } from "./definition/platform.ts";
import type { Options } from "./options.ts";
import { renderReport } from "./output/report.ts";
import { RECONCILIATION_FILE, UNRESOLVED_FILE, renderReconciliation, renderResults, renderUnresolved } from "./output/results.ts";
import { createRunDirectory, writeResult } from "./output/runDirectory.ts";
import type { RunDirectory } from "./output/runDirectory.ts";
import type { Exclude } from "./project/glob.ts";
import { unusedGlobWarning } from "./project/glob.ts";
import { scanProject } from "./project/scan.ts";
import type { ProjectScan } from "./project/scan.ts";
import { checkCoverage, screenNames } from "./reach/coverage.ts";
import type { RouteCoverage } from "./reach/coverage.ts";
import { describeEntryWarning, rejectExcludedEntrypoints, resolveEntrypoints } from "./reach/entrypoints.ts";
import type { EntryWarning } from "./reach/entrypoints.ts";
import { computeReach } from "./reach/reach.ts";
import { Codebase } from "./source/codebase.ts";
import type { MeasuredFile } from "./source/codebase.ts";

/** 外の世界との接点。テストで差し替える。 */
export interface Environment {
  stdout(text: string): void;
  stderr(text: string): void;
  /** 相対パスの基準。 */
  cwd: string;
  now(): Date;
  /** 実行 ID に使う 4 バイトの乱数。 */
  randomBytes(): Uint8Array;
  allocate: typeof allocate;
}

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
export function analyze(options: Options, env: Environment, onCreate: (directory: RunDirectory) => void): boolean {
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

  const allocation = env.allocate({ mode: options.allocation, featureIds: definition.features.map((f) => f.featureId), files, declarations, visits, platformRules });
  warnAboutPlatform(allocation.platform, env);
  const reconciliation = reconcile(allocation);
  const { runId } = directory;
  const { files: results, csvGuarded } = renderResults(runId, allocation, reconciliation, options.formats);
  for (const { name, content } of results) writeResult(directory, name, content);
  if (options.formats.includes("md")) {
    writeResult(directory, "report.md", renderReport({ runId, startedAt, definition, scan, files, graph, entryWarnings, coverage, allocation, reconciliation, csvGuarded }));
  }
  writeResult(directory, UNRESOLVED_FILE, renderUnresolved(graph.unresolved));
  // 最後に書く。これがあれば、結果がすべて書けている。
  writeResult(directory, RECONCILIATION_FILE, renderReconciliation(runId, allocation, reconciliation));

  const { isBalanced, difference } = reconciliation;
  env.stdout(`按分と出力が終わりました（総量の整合 ${isBalanced ? "OK" : "NG"}）\n`);
  const status = isBalanced ? "OK" : `NG（差 code ${difference.code}、comment ${difference.comment}、blank ${difference.blank}）`;
  const failures = files.filter((f) => f.failure !== undefined).length;
  env.stdout(`要約：総量の整合 ${status}、未解決の呼び出し ${graph.unresolved.length} 件、解析不可のファイル ${failures} 件、出力先 ${directory.path}\n`);
  return isBalanced;
}

/** コンパイラを使うところ。対象のファイルを計測し、ルートと呼び出しを読む。 */
function inspect(definition: Definition, options: Options, env: Environment): Inspection {
  const { features } = definition;
  const compiler = new Compiler();
  try {
    const excludes = mergeGlobs(definition.excludes, options.excludes);
    const scan = scanProject(compiler, path.resolve(env.cwd, options.projectRoot), excludes);
    for (const warning of scan.warnings) env.stderr(`警告：${visible(warning)}。\n`);
    for (const { glob, matchedFiles } of scan.globUses) if (matchedFiles === 0) env.stderr(`警告：${unusedGlobWarning(glob)}。\n`);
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

function warnAboutEntries(warnings: readonly EntryWarning[], env: Environment): void {
  for (const warning of warnings) {
    const { subject, predicate } = describeEntryWarning(warning);
    env.stderr(`警告：機能 ${warning.featureId} の起点の${subject} ${visible(warning.text)} ${visible(predicate)}（ほかの起点の解析は続けます）。\n`);
  }
}

function warnAboutPlatform(uses: readonly PlatformUse[], env: Environment): void {
  for (const { rule, matched } of uses) if (matched === 0) env.stderr(`警告：${unusedRuleWarning(rule)}。\n`);
}

function warnAboutRoutes({ ignored, unassigned }: RouteCoverage, env: Environment): void {
  for (const { path, isKnown } of ignored) if (!isKnown) env.stderr(`警告：ignoredRoutes のパス ${visible(path)} に一致するルートがありません。\n`);
  for (const route of unassigned) {
    env.stderr(`警告：ルート ${visible(route.path)}（${visible(route.relativePath)}:${route.line}、${visible(screenNames(route))}）をどの機能にも割り当てていません。\n`);
  }
  if (unassigned.length > 0) {
    const screens = unassigned.length === 1 ? "この画面" : "これらの画面";
    env.stderr(`  ${screens}だけが使うコードは未到達に入ります。機能の entrypoints に route を足すか、わざと外すならエントリポイント定義の ignoredRoutes に書いてください。\n`);
  }
}
