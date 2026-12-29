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
import type { CallGraph } from "../src/analysis/callGraph.ts";
import type { Passing } from "../src/analysis/callers.ts";
import type { Route } from "../src/analysis/routes.ts";
import type { Definition, Entrypoint } from "../src/definition/definition.ts";
import { checkCoverage, screenNames } from "../src/reach/coverage.ts";
import { describeEntryWarning, rejectExcludedEntrypoints, resolveEntrypoints } from "../src/reach/entrypoints.ts";
import { computeReach } from "../src/reach/reach.ts";
import type { Unit } from "../src/source/codebase.ts";
import { problemsOf } from "./helpers.ts";

/** `"a>b"` は a から b への辺。渡され方を付ければ、条件のある辺になる。 */
function graphOf(...edges: (string | [string, ...Passing[]])[]): CallGraph {
  return {
    edges: edges.map((edge) => {
      const [text, ...passedBy] = typeof edge === "string" ? [edge] : edge;
      const [caller, callee] = text.split(">") as [string, string];
      return { caller, callee, ...(passedBy.length > 0 ? { passedBy } : {}) };
    }),
    inlineFunctions: new Set(["(関数)"]),
    unresolved: [],
    externalCalls: 0,
  };
}

/** 機能ごとの到達した単位。 */
function reached(graph: CallGraph, entries: Record<string, string[]>): Record<string, string> {
  const visits = visitsOf(graph, entries);
  return Object.fromEntries(Object.keys(entries).map((id) => [id, visits.filter((v) => v.featureId === id).map((v) => v.signature).join(" ")]));
}

const visitsOf = (graph: CallGraph, entries: Record<string, string[]>) =>
  computeReach(
    Object.entries(entries).map(([featureId, signatures]) => ({ featureId, signatures: new Set(signatures) })),
    graph,
  );

describe("到達", () => {
  test("起点から辺をたどる。輪があっても止まり、単位でない関数は通り道にするだけで数えない", () => {
    const graph = graphOf("a>b", "b>a", "b>(関数)", "(関数)>c", "x>y");
    assert.deepEqual(reached(graph, { F: ["a"], G: ["c"], H: [] }), { F: "a b c", G: "c", H: "" });
  });

  test("機能は ID の順に並べる", () => {
    assert.deepEqual(visitsOf(graphOf(), { B: ["u"], a: ["u"], A: ["u"] }).map((v) => v.featureId), ["A", "B", "a"]);
  });

  test("その機能がたどる呼び出しだけを、呼び出し先ごとに数える", () => {
    const graph = graphOf("a>u", "a>u", "a>(関数)", "(関数)>u", "b>u", "u>a", ["u>save", { by: "a", to: "u" }], ["u>save", { by: "b", to: "u" }]);
    const counts = visitsOf(graph, { F: ["a"], G: ["b"] }).map((v) => `${v.featureId} ${v.signature}${v.isEntrypoint ? "!" : ""} ${v.callCount}`);
    // G は u から a へも届くので、a からの呼び出しと、a が渡した save も数える。
    assert.deepEqual(counts, ["F a! 1", "F save 1", "F u 3", "G a 1", "G b! 0", "G save 2", "G u 4"]);
  });

  test("流れてきた関数への辺は、渡した側に到達した機能だけがたどる", () => {
    const graph = graphOf("page1>button", "page2>button", ["button>save1", { by: "page1", to: "button" }], ["button>save2", { by: "page2", to: "button" }]);
    assert.deepEqual(reached(graph, { F: ["page1"], G: ["page2"] }), { F: "button page1 save1", G: "button page2 save2" });
  });

  test("渡した側に後から到達しても、辺をたどる", () => {
    const graph = graphOf("a>button", ["button>save", { by: "far" }], "a>b", "b>c", "c>far");
    assert.deepEqual(reached(graph, { F: ["a"] }), { F: "a b button c far save" });
  });

  test("渡した側にも受け取った側にもどの機能も到達しなければ、条件なしでたどる", () => {
    const outside = graphOf("page>use", ["use>notify", { by: "App", to: "Provider" }]);
    assert.deepEqual(reached(outside, { F: ["page"] }), { F: "notify page use" });
    // 受け取った側に機能が到達していれば、機能の側からの呼び出しなので、届かない単位の渡した関数は来ない。
    const inside = graphOf("page>button", ["button>save", { by: "other", to: "button" }]);
    assert.deepEqual(reached(inside, { F: ["page"] }), { F: "button page" });
    // 別の機能が渡した側に到達していれば、その機能だけのものとする。
    const another = graphOf("page>use", ["use>notify", { by: "App" }]);
    assert.deepEqual(reached(another, { F: ["page"], G: ["App"] }), { F: "page use", G: "App" });
  });
});

const unit = (signature: string): Unit => ({ signature, relativePath: signature.split("#")[0]!, name: signature.split("#")[1]!, start: 0, end: 0, lines: { code: 0, comment: 0, blank: 0 } });

function route(path: string, screens: string[], more: { wrappers?: string[]; otherTags?: string[]; excludedFile?: string } = {}): Route {
  const units = screens.map((name) => unit(`${name}.tsx#${name}`));
  return {
    path,
    relativePath: "main.tsx",
    line: 1,
    units,
    wrappers: units.filter((u) => more.wrappers?.includes(u.name)),
    otherTags: more.otherTags ?? [],
    excludedFile: more.excludedFile,
  };
}

function definitionOf(features: Record<string, string[]>, ignoredRoutes: string[] = []): Definition {
  const entrypoint = (text: string, i: number): Entrypoint => ({ kind: text.includes("#") ? "unit" : "route", text, item: `entrypoints[${i}]`, line: i + 1 });
  return { features: Object.entries(features).map(([featureId, texts]) => ({ featureId, description: undefined, entrypoints: texts.map(entrypoint) })), ignoredRoutes, excludes: [] };
}

describe("起点", () => {
  test("ルートは画面の単位、unit はそのシグネチャを起点にし、見つからないものは警告にする", () => {
    const routes = [route("/a", ["Guard", "A"]), route("/a", ["A2"]), route("/b", [], { otherTags: ["Made"] }), route("/c", ["Guard"], { otherTags: ["withAuth"] })];
    const { features } = definitionOf({ F: ["a/", "x.ts#x", "x.ts#none"], G: ["/b", "/c", "/none"] });
    const { entries, warnings } = resolveEntrypoints(features, routes, new Set(["x.ts#x"]));
    assert.deepEqual(entries.map((e) => [e.featureId, [...e.signatures]]), [
      ["F", ["Guard.tsx#Guard", "A.tsx#A", "A2.tsx#A2", "x.ts#x"]],
      ["G", ["Guard.tsx#Guard"]],
    ]);
    assert.deepEqual(warnings.map((w) => { const { subject, predicate } = describeEntryWarning(w); return `${w.featureId} ${subject} ${w.text} ${predicate}`; }), [
      "F シグネチャ x.ts#none に一致する単位がありません",
      "G パス /b のルートの element が単位に当たりません",
      "G パス /c のルートの element の中の部品 withAuth が単位に当たりません",
      "G パス /none に一致するルートがありません",
    ]);
  });

  test("除外したファイルにある起点は、まとめて入力の誤りにする", () => {
    const { features } = definitionOf({ F: ["/a", "gen/x.ts#x", "ok.ts#x"] });
    const problems = problemsOf(() => rejectExcludedEntrypoints(features, [route("/a", [], { excludedFile: "gen/a.tsx" })], new Set(["gen/a.tsx", "gen/x.ts"]), "fsa.yaml"));
    assert.deepEqual(problems.map((p) => [p.reason, p.file, p.line, p.item]), [
      ["機能 F の起点のパス /a のルートの element が、除外したファイル gen/a.tsx にあります", "fsa.yaml", 1, "entrypoints[0]"],
      ["機能 F の起点のシグネチャ gen/x.ts#x が、除外したファイル gen/x.ts にあります", "fsa.yaml", 2, "entrypoints[1]"],
    ]);
  });
});

describe("ルートの割り当て", () => {
  const unassigned = (definition: Definition, ...routes: Route[]) => checkCoverage(definition, routes).unassigned.map((r) => `${r.path} ${screenNames(r)}`);

  test("機能のルートか ignoredRoutes にあるか、画面が機能の unit にあれば、割り当て済み", () => {
    const definition = definitionOf({ F: ["/a/", "B.tsx#B", "Guard.tsx#Guard"] }, ["*"]);
    const routes = [route("/a", ["A"]), route("/*", ["NotFound"]), route("/b", ["Guard", "B"], { wrappers: ["Guard"] }), route("/c", ["Guard", "C"], { wrappers: ["Guard"] })];
    assert.deepEqual(unassigned(definition, ...routes), ["/c Guard、C"]);
  });

  test("自前の部品を描かないルートと、画面を除外したルートは数えない。包む部品だけのルートは、それを画面とみなす", () => {
    const definition = definitionOf({ F: ["Guard.tsx#Guard"] });
    const routes = [route("/a", []), route("/b", [], { otherTags: ["Made"] }), route("/c", ["C"], { excludedFile: "c.tsx" }), route("/d", ["Guard"], { wrappers: ["Guard"] })];
    assert.deepEqual(unassigned(definition, ...routes), ["/b Made"]);
  });

  test("ignoredRoutes に一致するルートがあるかを確かめる", () => {
    const { ignored, routeCount } = checkCoverage(definitionOf({ F: ["/a"] }, ["login/", "/none"]), [route("/login", ["Login"])]);
    assert.deepEqual([ignored, routeCount], [[{ path: "login/", isKnown: true }, { path: "/none", isKnown: false }], 1]);
  });
});
