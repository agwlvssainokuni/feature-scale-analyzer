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

import { describe, test } from "node:test";
import assert from "node:assert/strict";
import type { Route } from "../src/analysis/routes.ts";
import { parseDefinition } from "../src/definition/definition.ts";
import { findCandidates } from "../src/suggest/candidates.ts";
import { renderTemplate } from "../src/suggest/template.ts";

const unit = (name: string) => ({ name }) as Route["units"][number];

function route(path: string, screens: readonly string[], more: Partial<Route> = {}): Route {
  return { path, relativePath: "src/main.tsx", line: 1, units: screens.map(unit), wrappers: [], otherTags: [], excludedFile: undefined, ...more };
}

const idsOf = (...routes: Route[]) => findCandidates(routes).candidates.map((c) => c.featureId);

describe("機能の候補", () => {
  test("同じパスのルートを 1 つにまとめ、画面の名前を説明にする", () => {
    const guard = unit("Guard");
    const { candidates } = findCandidates([route("/a", ["A", "B"]), route("/a", ["B", "C"]), route("/b", [], { units: [guard, unit("D")], wrappers: [guard] }), route("/c", [], { units: [guard], wrappers: [guard] })]);
    assert.deepEqual(candidates, [
      { featureId: "A", description: "A、B、C", route: "/a" },
      { featureId: "B", description: "D", route: "/b" },
      { featureId: "C", description: "Guard", route: "/c" },
    ]);
  });

  test("計測に関わらないルートは候補にせず、単位に当たらないルートだけを知らせる", () => {
    const redirect = route("/old", []);
    const excluded = route("/dev", ["Dev"], { excludedFile: "src/dev.tsx" });
    const made = route("/made", [], { otherTags: ["Made"] });
    const { candidates, unusable } = findCandidates([redirect, excluded, made, route("/a", [], { otherTags: ["Made"] }), route("/a", ["A"])]);
    assert.deepEqual([candidates.map((c) => c.route), unusable], [["/a"], [made]]);
  });

  test("機能 ID は、パスの語をつないだ大文字にし、語がなければ画面の名前から作る", () => {
    assert.deepEqual(idsOf(route("/orders/:orderId/edit-form", ["A"]), route("/", ["HomePage"]), route("/*", ["NotFound"]), route("/受注", ["HTTPPage"]), route("/注", ["画面"])), [
      "ORDERS_ORDER_ID_EDIT_FORM",
      "HOME_PAGE",
      "NOT_FOUND",
      "HTTP_PAGE",
      "FEATURE",
    ]);
  });

  test("機能 ID が重なれば番号を付け、64 文字に収める", () => {
    assert.deepEqual(idsOf(route("/a", ["X"]), route("/:a", ["X"]), route("/a/2", ["X"]), route("/A", ["X"])), ["A", "A_3", "A_2", "A_4"]);
    const long = "x".repeat(70);
    assert.deepEqual(idsOf(route(`/${long}`, ["X"]), route(`/:${long}`, ["X"])), ["X".repeat(64), `${"X".repeat(62)}_2`]);
  });
});

test("ひな形は、記号を含む値も同じ値のまま読める定義になる", () => {
  const candidates = [{ featureId: "A", description: 'A"、\\B: #1', route: "/a/:id?" }, { featureId: "B", description: "画面", route: "/*" }];
  const { features } = parseDefinition(renderTemplate(candidates), "t");
  assert.deepEqual(features.map((f) => [f.featureId, f.description]), candidates.map((c) => [c.featureId, c.description]));
  assert.match(renderTemplate([]), /候補がありませんでした[^]*\nfeatures: \[\]\n$/);
});
