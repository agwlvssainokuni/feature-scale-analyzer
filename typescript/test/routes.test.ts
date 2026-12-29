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
import { DeclaredCallees } from "../src/analysis/declared.ts";
import { readRoutes } from "../src/analysis/routes.ts";
import { normalizeRoutePath } from "../src/analysis/writtenRoutes.ts";
import { Exclude } from "../src/project/glob.ts";
import { REACT_TYPES, codebaseOf } from "./helpers.ts";
import type { Files } from "./helpers.ts";

const IMPORTS = 'import { Routes, Route, Navigate, Outlet, createBrowserRouter } from "react-router";\nimport { lazy } from "react";\n';
const SCREENS = "export function A() { return null; }\nexport function B() { return null; }\nexport function C() { return null; }\nexport function Guard(props: { children?: unknown; fallback?: unknown }) { return props.children; }\n";

function routesOf(files: Files, ...excludes: string[]) {
  const codebase = codebaseOf({ ...REACT_TYPES, ...files }, excludes.map((text) => new Exclude(text, "OPTION")));
  return readRoutes(codebase, new DeclaredCallees(codebase)).routes;
}

/** 画面を screens.tsx に置き、body を main.tsx に書いたときの、ルートのパスと画面の単位。 */
function pathsOf(body: string, more: Files = {}): string[] {
  const main = `${IMPORTS}import { A, B, C, Guard } from "./screens";\n${body}`;
  return routesOf({ "screens.tsx": SCREENS, "main.tsx": main, ...more }).map((r) => `${r.path} ${r.units.map((u) => u.name).join("・")}`.trim());
}

test("パスは、先頭の / を 1 つにし、続いた / と末尾の / を除いてそろえる", () => {
  assert.deepEqual(["", "/", "a", "/a/", "a//b", "*", "/a/*"].map(normalizeRoutePath), ["/", "/", "/a", "/a", "/a/b", "/*", "/a/*"]);
});

describe("ルートの読み取り", () => {
  test("オブジェクトの配列：入れ子・index・レイアウト", () => {
    const found = pathsOf(`
createBrowserRouter([
  { path: "/", element: <A />, children: [{ index: true, element: <B /> }, { path: "users/:id", element: <C /> }] },
  { element: <Guard />, children: [{ path: "inside", element: <A /> }, { index: true, element: <C /> }] },
]);
`);
    assert.deepEqual(found, ["/ A", "/ B", "/ C", "/inside A", "/users/:id C"]);
  });

  test("<Routes>：入れ子・フラグメント・条件式", () => {
    const found = pathsOf(`
const DEV = true;
const extra = <Route path="extra" element={<C />} />;
export const App = () => (
  <Routes>
    <Route path="/users" element={<Guard />}>
      <Route index element={<A />} />
      <Route path={"new"} element={<B />} />
    </Route>
    <>{DEV && <Route path="dev" element={<C />} />}{DEV ? <Route path="yes" /> : <Route path="no" />}</>
    {extra}
    <Route index={false} element={<A />} />
  </Routes>
);
`);
    assert.deepEqual(found, ["/dev C", "/extra C", "/no", "/users Guard", "/users A", "/users/new B", "/yes"]);
  });

  test("const の変数とプロパティを通した値は、別のファイルのものも読む", () => {
    const found = pathsOf(
      `
import users, { PATHS } from "./users";
const children = [...users, { path: PATHS.detail, element: page() }];
const page = () => <A />;
const element = <Guard><B /></Guard>;
const home = { path: "/", children, element };
createBrowserRouter([home]);
`,
      { "users.tsx": 'import { C } from "./screens";\nexport const PATHS = { detail: "detail" };\nexport default [{ path: "users", element: <C /> }];\n' },
    );
    assert.deepEqual(found, ["/ Guard・B", "/detail page", "/users C"]);
  });

  test("書いたとおりに決まらない値は読まない。互いを含む配列でも止まる", () => {
    const found = pathsOf(`
let changing = "a";
const make = () => [{ path: "made", element: <A /> }];
const first: object[] = [{ path: "first", children: [] as object[] }, ...second()];
function second(): object[] { return first; }
const loop: object[] = [{ path: "loop", get children() { return loop; } }, { path: "again", children: [...[]] }];
export const start = (given: object[]) => {
  createBrowserRouter([{ path: changing, element: <A /> }, ...make(), ...given]);
  createBrowserRouter(loop);
  createBrowserRouter(first);
};
const self: { path: string; children: unknown }[] = [{ path: "self", get children() { return self; } }];
const knot: unknown = [{ path: "knot", children: knot }];
createBrowserRouter(knot as object[]);
createBrowserRouter(self);
`);
    assert.deepEqual(found, ["/again", "/first", "/knot", "/loop", "/self"]);
  });

  test("画面を包む部品と中の画面の両方を起点にする。属性の部品と、変数で置いた画面も含む", () => {
    const [route] = routesOf({
      "screens.tsx": SCREENS,
      "main.tsx": `${IMPORTS}import { A, B, C, Guard } from "./screens";
const inner = <B />;
createBrowserRouter([{ path: "/", element: <Guard fallback={<C />}>{inner}<div><A /></div></Guard> }]);
`,
    });
    assert.deepEqual([route?.units.map((u) => u.name), route?.wrappers.map((u) => u.name), route?.line], [["Guard", "C", "B", "A"], ["Guard"], 5]);
  });

  test("lazy で読む画面。ルートの lazy は、モジュールの Component を描く", () => {
    const users = "export default function Users() { return null; }\nexport function Component() { return null; }\n";
    const found = pathsOf(
      `
const Users = lazy(() => import("./users"));
createBrowserRouter([
  { path: "a", element: <Users /> },
  { path: "b", lazy: () => import("./users") },
  { path: "c", lazy: async () => { const m = await import("./users"); return { Component: m.default }; } },
]);
`,
      { "users.tsx": users },
    );
    assert.deepEqual(found, ["/a Users", "/b Component", "/c Users"]);
  });

  test("画面の中の <Routes> は、末尾が * のルートの下に置く", () => {
    const found = pathsOf(`
const Inner = lazy(() => import("./inner"));
const Between = () => <Inner />;
export const App = () => <Routes><Route path="/admin/*" element={<Between />} /><Route path="other" element={<A />} /></Routes>;
`, {
      "inner.tsx": `${IMPORTS}import { A, B } from "./screens";
export default function Inner() { return <Routes><Route index element={<A />} /><Route path="users/*" element={<Users />} /></Routes>; }
function Users() { return <Routes><Route path=":id" element={<B />} /></Routes>; }
`,
    });
    assert.deepEqual(found, ["/admin A", "/admin/* Between", "/admin/users/* Users", "/admin/users/:id B", "/other A"]);
  });

  test("描く側の分からない <Routes> と、輪になったものは、根から読む", () => {
    const found = pathsOf(`
export const App = () => <Routes><Route path="a" element={<Screen />} /></Routes>;
const Screen = () => <Routes><Route path="b" element={<A />} /></Routes>;
const X = () => <Routes><Route path="x/*" element={<Y />} /></Routes>;
const Y = () => <Routes><Route path="y/*" element={<X />} /></Routes>;
`);
    assert.deepEqual(found, ["/a Screen", "/b A", "/x/* Y", "/x/y/* X"]);
  });

  test("単位でない部品と、除外したファイルの部品を覚える", () => {
    const files = {
      "gen/page.tsx": "export function Page() { return null; }\n",
      "main.tsx": `${IMPORTS}import { Page } from "./gen/page";
const make = () => () => null;
const Made = make();
createBrowserRouter([{ path: "a", element: <Made /> }, { path: "b", element: <Page /> }, { path: "c", element: <Navigate to="/a" /> }]);
`,
    };
    assert.deepEqual(
      routesOf(files, "gen/**").map((r) => [r.path, r.units, r.otherTags, r.excludedFile]),
      [
        ["/a", [], ["Made"], undefined],
        ["/b", [], [], "gen/page.tsx"],
        ["/c", [], [], undefined],
      ],
    );
  });
});
