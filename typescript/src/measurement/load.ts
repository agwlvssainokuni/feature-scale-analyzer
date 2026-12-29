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

import fs from "node:fs";
import path from "node:path";
import { ALLOCATION_MODES } from "../allocation/allocate.ts";
import type { AllocationMode } from "../allocation/allocate.ts";
import type { UnresolvedCall } from "../analysis/callGraph.ts";
import { UNRESOLVED_REASONS } from "../analysis/callees.ts";
import type { DeclarationLines } from "../analysis/declarationLines.ts";
import { LINE_KINDS, addLines, noLines } from "../core/amounts.ts";
import type { LineCounts } from "../core/amounts.ts";
import { errorName } from "../core/problems.ts";
import { groupBy } from "../core/text.ts";
import { patternProblem } from "../definition/platform.ts";
import type { PlatformRule } from "../definition/platform.ts";
import { OUTPUT_FORMATS } from "../output/results.ts";
import type { OutputFormat } from "../output/results.ts";
import { Exclude, globProblem } from "../project/glob.ts";
import { ENTRY_WARNING_REASONS } from "../reach/entrypoints.ts";
import type { Visit } from "../reach/reach.ts";
import type { MeasuredFile } from "../source/codebase.ts";
import { JsonValue, fail } from "./jsonValue.ts";
import type { Measurement } from "./measurement.ts";
import { INTERMEDIATE, SCHEMA_VERSION } from "./save.ts";

/** 保存してある実行。 */
export interface SavedRun {
  runId: string;
  mode: AllocationMode;
  formats: OutputFormat[];
  measurement: Measurement;
}

/** 実行のディレクトリの中間データを読む。形や行の数が合わなければ、入力の誤りにする。name は、利用者が書いたままのパス。 */
export function loadRun(directory: string, name: string): SavedRun {
  return new RunLoader(directory, name).load();
}

class RunLoader {
  private readonly directory: string;
  private readonly name: string;

  constructor(directory: string, name: string) {
    this.directory = directory;
    this.name = name;
  }

  load(): SavedRun {
    const run = JsonValue.parse(this.read(INTERMEDIATE.run), { file: this.shownPath(INTERMEDIATE.run) });
    const schemaVersion = run.get("schemaVersion");
    if (schemaVersion.text() !== SCHEMA_VERSION) schemaVersion.fail(`中間データの形の版が ${SCHEMA_VERSION} ではありません`);
    const runId = run.get("runId").text();

    const features = run.get("features").list().map((f) => ({ featureId: f.get("featureId").text(), description: f.get("description").optionalText() }));
    checkUnique(run.get("features"), features.map((f) => f.featureId), "機能");
    const files = this.readFiles(runId);
    const signatures = new Set(files.flatMap((f) => f.units.map((u) => u.signature)));
    return {
      runId,
      mode: run.get("allocationMode").oneOf(ALLOCATION_MODES),
      formats: run.get("formats").list().map((f) => f.oneOf(OUTPUT_FORMATS)),
      measurement: {
        features,
        platformRules: readRules(run.get("platformRules")),
        files,
        declarations: this.readDeclarations(runId, files, signatures),
        visits: this.readVisits(runId, new Set(features.map((f) => f.featureId)), signatures),
        unresolved: this.rows(INTERMEDIATE.unresolved, runId).map(readUnresolved),
        ...readFindings(run),
      },
    };
  }

  private readFiles(runId: string): MeasuredFile[] {
    const units = this.rows(INTERMEDIATE.units, runId).map((row) => {
      const relativePath = row.get("relativePath").text();
      const signature = row.get("signature").text();
      if (!signature.startsWith(`${relativePath}#`)) row.get("signature").fail("シグネチャが <相対パス>#<名前> の形ではありません");
      return { row, relativePath, unit: { signature, name: signature.slice(relativePath.length + 1), lines: row.get("lines").lines() } };
    });
    checkUniqueRows(units.map(({ row, unit }) => [row, unit.signature]), "単位");
    const unitsByFile = groupBy(units, (u) => u.relativePath);

    const rows = this.rows(INTERMEDIATE.files, runId).map((row) => [row, row.get("relativePath").text()] as const);
    checkUniqueRows(rows, "ファイル");
    const paths = new Set(rows.map(([, relativePath]) => relativePath));
    for (const { row, relativePath } of units) if (!paths.has(relativePath)) row.get("relativePath").fail(`ファイルが ${INTERMEDIATE.files} にありません`);

    return rows.map(([row, relativePath]) => {
      const owned = unitsByFile.get(relativePath) ?? [];
      const file: MeasuredFile = {
        relativePath,
        totals: row.get("totals").lines(),
        units: owned.map((u) => u.unit),
        outside: row.get("outsideUnit").lines(),
        unattributed: row.get("unattributed").lines(),
        failure: row.get("parseFailureReason").optionalText(),
      };
      if (file.failure !== undefined && owned.length > 0) row.fail("解析不可のファイルに単位があります");
      const sum = sumOf([...file.units.map((u) => u.lines), file.outside, file.unattributed]);
      if (LINE_KINDS.some((kind) => sum[kind] !== file.totals[kind])) row.fail("単位・単位の外・未帰属の行の数の合計が、ファイルの行の数と合いません");
      return file;
    });
  }

  private readDeclarations(runId: string, files: readonly MeasuredFile[], signatures: ReadonlySet<string>): DeclarationLines[] {
    const holders = new Map(files.filter((f) => f.units.length === 0 && f.failure === undefined).map((f) => [f.relativePath, { limit: f.outside, sum: noLines() }]));
    return this.rows(INTERMEDIATE.declarations, runId).map((row) => {
      const relativePath = row.get("relativePath").text();
      const holder = holders.get(relativePath) ?? row.get("relativePath").fail(`単位のないファイルとして ${INTERMEDIATE.files} にありません`);
      const lines = row.get("lines").lines();
      addLines(holder.sum, lines);
      if (LINE_KINDS.some((kind) => holder.sum[kind] > holder.limit[kind])) row.fail("宣言の行の数の合計が、ファイルの行の数を超えています");
      const usedBy = row.get("usedBy").list().map((user) => known(user, signatures, "単位"));
      return { relativePath, name: row.get("name").text(), lines, usedBy: new Set(usedBy) };
    });
  }

  private readVisits(runId: string, featureIds: ReadonlySet<string>, signatures: ReadonlySet<string>): Visit[] {
    const visits = this.rows(INTERMEDIATE.reach, runId).map((row) => {
      const visit: Visit = {
        featureId: known(row.get("featureId"), featureIds, "機能"),
        signature: known(row.get("signature"), signatures, "単位"),
        isEntrypoint: row.get("isEntrypoint").flag(),
        callCount: row.get("callCount").count(),
      };
      // 呼び出しの数の比で分けるときの重みが 0 になり、行の行き先がなくなる。
      if (!visit.isEntrypoint && visit.callCount === 0) row.fail("起点でも、呼び出しで届いたのでもない単位です");
      return { row, visit };
    });
    checkUniqueRows(visits.map(({ row, visit }) => [row, `${visit.featureId} → ${visit.signature}`]), "到達");
    return visits.map(({ visit }) => visit);
  }

  /** JSON Lines の行。ほかの実行のものが混ざっていれば誤りにする。 */
  private rows(file: string, runId: string): JsonValue[] {
    return this.read(file)
      .split("\n")
      .flatMap((text, i) => {
        if (text.trim() === "") return [];
        const row = JsonValue.parse(text, { file: this.shownPath(file), line: i + 1 });
        const id = row.get("runId");
        return [id.text() === runId ? row : id.fail(`実行 ID が ${INTERMEDIATE.run} と違います`)];
      });
  }

  private read(file: string): string {
    try {
      return fs.readFileSync(path.join(this.directory, file), "utf8");
    } catch (e) {
      return fail({ file: this.shownPath(file), item: "--run-dir" }, `実行の中間データを読めません（${errorName(e)}）`);
    }
  }

  private shownPath(file: string): string {
    return path.join(this.name, file);
  }
}

function readRules(list: JsonValue): PlatformRule[] {
  const rules = list.list().map((row): PlatformRule => {
    const rule: PlatformRule = { ruleId: row.get("ruleId").text(), kind: row.get("kind").oneOf(["file", "unit"]), pattern: row.get("pattern").text() };
    const [reason] = patternProblem(rule.kind, rule.pattern) ?? [];
    return reason === undefined ? rule : row.get("pattern").fail(reason);
  });
  checkUnique(list, rules.map((r) => r.ruleId), "規則");
  return rules;
}

/** 按分には使わず、レポートに書くもの。 */
function readFindings(run: JsonValue): Pick<Measurement, "externalCalls" | "entryWarnings" | "coverage" | "scan"> {
  const routes = run.get("routes");
  return {
    externalCalls: run.get("externalCalls").count(),
    entryWarnings: run.get("entryWarnings").list().map((row) => {
      const reason = row.get("reason").oneOf(ENTRY_WARNING_REASONS);
      return { featureId: row.get("featureId").text(), reason, text: row.get("text").text(), ...(reason === "PART_NOT_UNIT" ? { tag: row.get("tag").text() } : {}) };
    }),
    coverage: {
      routeCount: routes.get("routeCount").count(),
      unassigned: routes.get("unassigned").list().map((row) => ({
        path: row.get("path").text(),
        relativePath: row.get("relativePath").text(),
        line: row.get("line").count(),
        screens: row.get("screens").text(),
      })),
      ignored: routes.get("ignored").list().map((row) => ({ path: row.get("path").text(), isKnown: row.get("isKnown").flag() })),
    },
    scan: {
      globUses: run.get("excludes").list().map((row) => {
        const pattern = row.get("pattern").text();
        const problem = globProblem(pattern, "除外のパターン");
        if (problem !== undefined) row.get("pattern").fail(problem);
        return { glob: new Exclude(pattern, row.get("origin").oneOf(["DEFINITION", "OPTION"])), matchedFiles: row.get("matchedFiles").count() };
      }),
      followedConfigs: run.get("followedConfigs").list().map((row) => ({ relativePath: row.get("relativePath").text(), targetCount: row.get("targetCount").count() })),
      warnings: run.get("configWarnings").list().map((warning) => warning.text()),
    },
  };
}

function readUnresolved(row: JsonValue): UnresolvedCall {
  return {
    reason: row.get("reason").oneOf(UNRESOLVED_REASONS),
    path: row.get("path").text(),
    line: row.get("line").count(),
    column: row.get("column").count(),
    caller: row.get("caller").text(),
    expression: row.get("expression").text(),
  };
}

function known(value: JsonValue, names: ReadonlySet<string>, subject: string): string {
  const name = value.text();
  return names.has(name) ? name : value.fail(`中間データにない${subject}です：${name}`);
}

function checkUnique(list: JsonValue, names: readonly string[], subject: string): void {
  checkUniqueRows(names.map((name) => [list, name]), subject);
}

function checkUniqueRows(rows: readonly (readonly [JsonValue, string])[], subject: string): void {
  const seen = new Set<string>();
  for (const [row, name] of rows) {
    if (seen.has(name)) row.fail(`${subject}が重なっています：${name}`);
    seen.add(name);
  }
}

function sumOf(list: readonly LineCounts[]): LineCounts {
  const sum = noLines();
  for (const lines of list) addLines(sum, lines);
  return sum;
}
