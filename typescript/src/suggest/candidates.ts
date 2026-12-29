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

import type { Route } from "../analysis/routes.ts";
import { groupBy } from "../core/text.ts";

/** ルートのパス 1 つから作る、仮の機能。 */
export interface Candidate {
  featureId: string;
  /** 描く画面の名前。 */
  description: string;
  route: string;
}

export interface Suggestion {
  /** パスの順。 */
  candidates: Candidate[];
  /** 描く部品がどれも単位に当たらず、起点にできないルート。 */
  unusable: Route[];
}

/**
 * ルートのパスごとに、機能の候補を 1 つ作る。
 * 自前の部品を描かないルート（転送だけのものなど）と、画面を除外したルートは、計測に関わらないので候補にしない。
 */
export function findCandidates(routes: readonly Route[]): Suggestion {
  const measured = routes.filter((r) => r.excludedFile === undefined);
  const found = [...groupBy(measured.filter((r) => r.units.length > 0), (r) => r.path)].map(([route, same]) => ({ route, screens: [...new Set(same.flatMap(screensOf))] }));
  const ids = assignIds(found.map(({ route, screens }) => baseId(route) || baseId(screens.join(" ")) || "FEATURE"));
  const paths = new Set(found.map(({ route }) => route));
  return {
    candidates: found.map(({ route, screens }, i) => ({ featureId: ids[i]!, description: screens.join("、"), route })),
    unusable: measured.filter((r) => r.units.length === 0 && r.otherTags.length > 0 && !paths.has(r.path)),
  };
}

/** 画面の名前。包む部品だけのルートなら、それを画面とみなす。 */
function screensOf({ units, wrappers, otherTags }: Route): string[] {
  const screens = [...units.filter((u) => !wrappers.includes(u)).map((u) => u.name), ...otherTags];
  return screens.length > 0 ? screens : units.map((u) => u.name);
}

const ID_LENGTH = 64;

/** 英数字の語を `_` でつないだ、仮の機能 ID（`/orders/:orderId` は `ORDERS_ORDER_ID`）。使える字がなければ空。 */
function baseId(text: string): string {
  const words = text.replaceAll(/(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])/g, "_").replaceAll(/[^A-Za-z0-9]+/g, "_");
  return cut(words.replaceAll(/^_|_$/g, "").toUpperCase(), ID_LENGTH);
}

/** 同じ ID が続けば、2 つめから番号を付ける。番号を付けた ID は、ほかの候補の元の ID とも重ねない。 */
function assignIds(bases: readonly string[]): string[] {
  const reserved = new Set(bases);
  const seen = new Set<string>();
  return bases.map((base) => {
    if (!seen.has(base)) {
      seen.add(base);
      return base;
    }
    for (let n = 2; ; n++) {
      const id = `${cut(base, ID_LENGTH - `_${n}`.length)}_${n}`;
      if (reserved.has(id)) continue;
      reserved.add(id);
      return id;
    }
  });
}

function cut(id: string, length: number): string {
  return id.length <= length ? id : id.slice(0, length).replace(/_+$/, "");
}
