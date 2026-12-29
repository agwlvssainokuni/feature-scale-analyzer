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

import type { LineShares } from "../core/amounts.ts";
import { visible } from "../core/text.ts";
import type { PlatformRule } from "../definition/platform.ts";
import { Glob } from "../project/glob.ts";
import type { MeasuredFile } from "../source/codebase.ts";

/** 基盤コード定義の規則と、当たったもの。 */
export interface PlatformUse {
  rule: PlatformRule;
  /** 規則に当たるファイルか単位の数。先に書いた規則に数えたものも含む。 */
  matched: number;
  /** この規則に数えた行。 */
  lines: LineShares;
}

/** 1 つのファイルにも単位にも当たらない規則の警告。 */
export function unusedRuleWarning({ ruleId, kind, pattern }: PlatformRule): string {
  return `基盤コード定義の規則 ${ruleId}（${kind}: ${visible(pattern)}）に当たる${kind === "file" ? "ファイル" : "単位"}がありません（綴りの誤りの疑いがあります。解析は続けます）`;
}

/** 規則の当てはめ。ファイル単位の規則を先に、同じ種類の中では書いた順に見て、最初に当たったものを使う。 */
export class PlatformMatcher {
  private readonly rules: readonly PlatformRule[];
  private readonly globs: readonly { rule: PlatformRule; glob: Glob }[];
  private readonly rulesByUnit: ReadonlyMap<string, PlatformRule>;

  constructor(rules: readonly PlatformRule[]) {
    this.rules = rules;
    this.globs = rules.filter((rule) => rule.kind === "file").map((rule) => ({ rule, glob: new Glob(rule.pattern) }));
    // 後から入れたものが残るので、先に書いた規則を後に入れる。
    this.rulesByUnit = new Map(rules.filter((rule) => rule.kind === "unit").map((rule) => [rule.pattern, rule] as const).reverse());
  }

  ruleForFile(relativePath: string): PlatformRule | undefined {
    return this.globs.find(({ glob }) => glob.matches(relativePath))?.rule;
  }

  ruleForUnit(signature: string): PlatformRule | undefined {
    return this.rulesByUnit.get(signature);
  }

  /** 規則ごとの、当たるファイルか単位の数（書いた順）。 */
  countMatches(files: readonly MeasuredFile[]): { rule: PlatformRule; matched: number }[] {
    const signatures = new Set(files.flatMap((f) => f.units.map((u) => u.signature)));
    return this.rules.map((rule) => {
      const found = this.globs.find((g) => g.rule === rule);
      return { rule, matched: found ? files.filter((f) => found.glob.matches(f.relativePath)).length : Number(signatures.has(rule.pattern)) };
    });
  }
}
