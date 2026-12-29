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
import { normalizeRoutePath } from "../analysis/writtenRoutes.ts";
import type { Route } from "../analysis/routes.ts";
import { InputError } from "../core/problems.ts";
import type { Problem } from "../core/problems.ts";
import type { Entrypoint, Feature } from "../definition/definition.ts";
import { EXCLUDES_NAME } from "../project/glob.ts";

/** 定義に書いた起点が、単位に結び付かなかった理由。 */
export const ENTRY_WARNING_REASONS = ["NO_ROUTE", "NO_SCREEN", "PART_NOT_UNIT", "NO_UNIT"] as const;
export type EntryWarningReason = (typeof ENTRY_WARNING_REASONS)[number];

/** 起点が見つからなかったことの警告。解析は続ける。 */
export interface EntryWarning {
  featureId: string;
  reason: EntryWarningReason;
  /** 定義に書いたパスかシグネチャ。 */
  text: string;
  /** PART_NOT_UNIT のときの、部品のタグ。 */
  tag?: string;
}

/** 警告を、書いた起点に続く文にしたもの（「パス /a **に一致するルートがありません**」）。 */
export function describeEntryWarning({ reason, tag }: EntryWarning): { subject: string; predicate: string } {
  switch (reason) {
    case "NO_ROUTE":
      return { subject: "パス", predicate: "に一致するルートがありません" };
    case "NO_SCREEN":
      return { subject: "パス", predicate: "のルートの element が単位に当たりません" };
    case "PART_NOT_UNIT":
      return { subject: "パス", predicate: `のルートの element の中の部品 ${tag} が単位に当たりません` };
    case "NO_UNIT":
      return { subject: "シグネチャ", predicate: "に一致する単位がありません" };
  }
}

export interface FeatureEntries {
  featureId: string;
  /** 最初に到達する単位のシグネチャ。 */
  signatures: ReadonlySet<string>;
}

/** 機能の起点を単位に結び付ける。結果は書いた順。 */
export function resolveEntrypoints(features: readonly Feature[], routes: readonly Route[], signatures: ReadonlySet<string>): { entries: FeatureEntries[]; warnings: EntryWarning[] } {
  const warnings: EntryWarning[] = [];
  const entries = features.map(({ featureId, entrypoints }) => {
    const found = new Set<string>();
    for (const { kind, text } of entrypoints) {
      const warn = (reason: EntryWarningReason, tag?: string) => warnings.push({ featureId, reason, text, ...(tag === undefined ? {} : { tag }) });
      if (kind === "unit") {
        if (signatures.has(text)) found.add(text);
        else warn("NO_UNIT");
        continue;
      }
      const matched = routesAt(routes, text);
      const units = matched.flatMap((r) => r.units);
      for (const unit of units) found.add(unit.signature);
      if (matched.length === 0) warn("NO_ROUTE");
      else if (units.length === 0) warn("NO_SCREEN");
      // 包む部品だけが当たって、中の画面が落ちていることに気づけるようにする。
      else for (const tag of new Set(matched.flatMap((r) => r.otherTags))) warn("PART_NOT_UNIT", tag);
    }
    return { featureId, signatures: found };
  });
  return { entries, warnings };
}

function routesAt(routes: readonly Route[], path: string): Route[] {
  const normalized = normalizeRoutePath(path);
  return routes.filter((r) => r.path === normalized);
}

/** 起点のファイルを除外していれば、入力の誤りにする。知らせずに続けると、機能の規模が黙って小さくなるため。 */
export function rejectExcludedEntrypoints(features: readonly Feature[], routes: readonly Route[], excluded: ReadonlySet<string>, definitionName: string): void {
  const problems: Problem[] = [];
  for (const { featureId, entrypoints } of features) {
    for (const entrypoint of entrypoints) {
      for (const file of excludedFilesOf(entrypoint, routes, excluded)) {
        const where = entrypoint.kind === "unit" ? `起点のシグネチャ ${entrypoint.text} が` : `起点のパス ${entrypoint.text} のルートの element が`;
        problems.push({
          reason: `機能 ${featureId} の${where}、除外したファイル ${file} にあります`,
          file: definitionName,
          line: entrypoint.line,
          item: entrypoint.item,
          fix: `${EXCLUDES_NAME}を見直して起点のファイルを外さないようにするか、エントリポイント定義からその起点を外してください。`,
        });
      }
    }
  }
  if (problems.length > 0) throw new InputError(problems);
}

function excludedFilesOf({ kind, text }: Entrypoint, routes: readonly Route[], excluded: ReadonlySet<string>): string[] {
  if (kind === "route") return [...new Set(routesAt(routes, text).flatMap((r) => r.excludedFile ?? []))];
  const file = text.slice(0, text.indexOf("#"));
  return excluded.has(file) ? [file] : [];
}
