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

import { unusedRuleWarning } from "../allocation/platform.ts";
import type { PlatformUse } from "../allocation/platform.ts";
import { visible } from "../core/text.ts";
import type { Environment } from "../environment.ts";
import { unusedGlobWarning } from "../project/glob.ts";
import type { ProjectScan } from "../project/scan.ts";
import { screenNames } from "../reach/coverage.ts";
import type { RouteCoverage } from "../reach/coverage.ts";
import { describeEntryWarning } from "../reach/entrypoints.ts";
import type { EntryWarning } from "../reach/entrypoints.ts";

export function warnAboutScan({ warnings, globUses }: ProjectScan, env: Environment): void {
  for (const warning of warnings) env.stderr(`警告：${visible(warning)}。\n`);
  for (const { glob, matchedFiles } of globUses) if (matchedFiles === 0) env.stderr(`警告：${unusedGlobWarning(glob)}。\n`);
}

export function warnAboutEntries(warnings: readonly EntryWarning[], env: Environment): void {
  for (const warning of warnings) {
    const { subject, predicate } = describeEntryWarning(warning);
    env.stderr(`警告：機能 ${warning.featureId} の起点の${subject} ${visible(warning.text)} ${visible(predicate)}（ほかの起点の解析は続けます）。\n`);
  }
}

export function warnAboutPlatform(uses: readonly PlatformUse[], env: Environment): void {
  for (const { rule, matched } of uses) if (matched === 0) env.stderr(`警告：${unusedRuleWarning(rule)}。\n`);
}

export function warnAboutRoutes({ ignored, unassigned }: RouteCoverage, env: Environment): void {
  for (const { path, isKnown } of ignored) if (!isKnown) env.stderr(`警告：ignoredRoutes のパス ${visible(path)} に一致するルートがありません。\n`);
  for (const route of unassigned) {
    env.stderr(`警告：ルート ${visible(route.path)}（${visible(route.relativePath)}:${route.line}、${visible(screenNames(route))}）をどの機能にも割り当てていません。\n`);
  }
  if (unassigned.length > 0) {
    const screens = unassigned.length === 1 ? "この画面" : "これらの画面";
    env.stderr(`  ${screens}だけが使うコードは未到達に入ります。機能の entrypoints に route を足すか、わざと外すならエントリポイント定義の ignoredRoutes に書いてください。\n`);
  }
}
