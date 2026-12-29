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
import { normalizeRoutePath } from "../analysis/writtenRoutes.ts";
import type { Definition } from "../definition/definition.ts";

/** どの機能にも割り当てていないルート。 */
export interface UnassignedRoute {
  path: string;
  relativePath: string;
  line: number;
  /** 描く部品の名前（見せるためのもの）。 */
  screens: string;
}

/** 読み取ったルートを、もれなく機能に割り当ててあるか。 */
export interface RouteCoverage {
  /** 読み取ったルートの数。0 なら、割り当てのもれは分からない。 */
  routeCount: number;
  /** どの機能にも割り当てていないルート（読み取った順）。 */
  unassigned: UnassignedRoute[];
  /** ignoredRoutes のパス（書いた順）と、一致するルートがあるか。 */
  ignored: { path: string; isKnown: boolean }[];
}

/**
 * どの機能にも割り当てていないルートを探す。割り当てを忘れた画面だけが使うコードは、黙って未到達に入るため。
 * 自前の部品を描かないルート（転送だけのものなど）と、画面を除外したルートは、計測に関わらないので数えない。
 */
export function checkCoverage({ features, ignoredRoutes }: Definition, routes: readonly Route[]): RouteCoverage {
  const entrypoints = features.flatMap((f) => f.entrypoints);
  const assignedPaths = new Set([...entrypoints.filter((e) => e.kind === "route").map((e) => e.text), ...ignoredRoutes].map(normalizeRoutePath));
  const assignedUnits = new Set(entrypoints.filter((e) => e.kind === "unit").map((e) => e.text));

  const isAssigned = ({ path, units, wrappers, otherTags, excludedFile }: Route): boolean => {
    if (assignedPaths.has(path) || excludedFile !== undefined) return true;
    if (units.length === 0) return otherTags.length === 0;
    // 包む部品だけを起点にしても、中の画面を割り当てたことにはならない。
    const screens = units.filter((u) => !wrappers.includes(u));
    return (screens.length > 0 ? screens : units).some((u) => assignedUnits.has(u.signature));
  };

  const known = new Set(routes.map((r) => r.path));
  return {
    routeCount: routes.length,
    unassigned: routes.filter((r) => !isAssigned(r)).map((r) => ({ path: r.path, relativePath: r.relativePath, line: r.line, screens: screenNames(r) })),
    ignored: ignoredRoutes.map((path) => ({ path, isKnown: known.has(normalizeRoutePath(path)) })),
  };
}

/** ルートが描く部品の名前（見せるためのもの）。 */
export function screenNames({ units, otherTags }: Route): string {
  return [...units.map((u) => u.name), ...otherTags].join("、");
}
