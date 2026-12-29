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
import { buildCallGraph } from "../src/analysis/callGraph.ts";
import type { CallGraph } from "../src/analysis/callGraph.ts";
import { Callers } from "../src/analysis/callers.ts";
import { DeclaredCallees } from "../src/analysis/declared.ts";
import { Exclude } from "../src/project/glob.ts";
import { REACT_TYPES, codebaseOf } from "./helpers.ts";
import type { Files } from "./helpers.ts";

function graphOf(files: Files, ...excludes: string[]): CallGraph {
  const codebase = codebaseOf({ ...REACT_TYPES, ...files }, excludes.map((text) => new Exclude(text, "OPTION")));
  const declared = new DeclaredCallees(codebase);
  return buildCallGraph(codebase, declared, new Callers(codebase, declared), new Set());
}

/** 辺を `呼び出し元 → 呼び出し先` の形にする。渡した側の決まっている辺には `［渡した側＞受け取った側］` を付ける。 */
function edgesOf({ edges }: CallGraph): string[] {
  return edges.map(({ caller, callee, passedBy }) => `${caller} → ${callee}${passedBy ? `［${passedBy.map((p) => p.by + (p.to ? `＞${p.to}` : "")).join("、")}］` : ""}`).sort();
}

const unresolvedOf = ({ unresolved }: CallGraph) => unresolved.map((u) => `${u.path}:${u.line}:${u.column} ${u.reason} ${u.expression}`);

/** 1 つのファイルだけのグラフ。シグネチャのファイルの部分は省く。 */
function single(text: string) {
  const graph = graphOf({ "a.tsx": text });
  return { edges: edgesOf(graph).map((e) => e.replaceAll("a.tsx#", "")), unresolved: graph.unresolved.map((u) => `${u.reason} ${u.expression}`), external: graph.externalCalls };
}

describe("宣言から決まる呼び出し", () => {
  test("関数・クラス・部品の呼び出しを、ファイルをまたいで結ぶ", () => {
    const graph = graphOf({
      "lib.ts": `
export function load() {}
export class Cart { constructor() {} add() {} static make() { return new Cart(); } }
export { load as fetchAll };
export default function save() {}
`,
      "Page.tsx": `
import { Component } from "react";
import save, { Cart, fetchAll } from "./lib";
import * as lib from "./lib";
class Old extends Component { render() { return null; } }
function Row() { return null; }
export const Page = () => {
  fetchAll();
  save();
  lib.load();
  const cart = new Cart();
  cart.add();
  Cart["make"]();
  return <><Row /><div onClick={save} /><Old /></>;
};
`,
    });
    assert.deepEqual(edgesOf(graph), [
      "Page.tsx#Page → Page.tsx#Old.render",
      "Page.tsx#Page → Page.tsx#Row",
      "Page.tsx#Page → lib.ts#Cart.add",
      "Page.tsx#Page → lib.ts#Cart.constructor",
      "Page.tsx#Page → lib.ts#Cart.static:make",
      "Page.tsx#Page → lib.ts#load",
      "Page.tsx#Page → lib.ts#load",
      "Page.tsx#Page → lib.ts#save",
      "Page.tsx#Page → lib.ts#save",
      "lib.ts#Cart.static:make → lib.ts#Cart.constructor",
    ]);
    assert.deepEqual(graph.unresolved, []);
  });

  test("関数の中に書いた関数の呼び出しは、外側の単位のもの。モジュールの直下の呼び出しは数えない", () => {
    const { edges } = single(`
function log() {}
function run() { const inner = () => { log(); }; [1].forEach(() => log()); }
log();
const started = log();
`);
    assert.deepEqual(edges, ["run → log", "run → log"]);
  });

  test("引数と属性に書いた関数の名前も辺にする。オブジェクトのプロパティは値までたどる", () => {
    const { edges } = single(`
function save() {}
const load = () => {};
const actions = { save, open: load, inline: () => save() };
declare function use(...values: unknown[]): void;
function Page() { use(save, actions.open, actions.save, actions.inline, actions); return <a href="x" title={load} />; }
`);
    assert.deepEqual(edges, ["(単位でない関数 4:45) → save", "Page → (単位でない関数 4:45)", "Page → load", "Page → load", "Page → save", "Page → save"]);
  });

  test("lazy で読む部品は、読み込む先の部品とみなす", () => {
    const graph = graphOf({
      "Users.tsx": "export default function Users() { return null; }\nexport function Detail() { return null; }\n",
      "App.tsx": `
import { lazy } from "react";
const retry = <T,>(load: () => Promise<T>) => load;
const Users = lazy(() => import("./Users"));
const Detail = lazy(retry(() => import("./Users").then((m) => ({ default: m.Detail }))));
const Same = lazy(() => import("./Users").then(({ Detail }) => ({ default: Detail })));
const pages = { Users: lazy(() => import("./Users")) };
export function App() { return <><Users /><Detail /><Same /><pages.Users /></>; }
`,
    });
    assert.deepEqual(edgesOf(graph), [
      "App.tsx#App → Users.tsx#Detail",
      "App.tsx#App → Users.tsx#Detail",
      "App.tsx#App → Users.tsx#Users",
      "App.tsx#App → Users.tsx#Users",
    ]);
  });

  test("ソースの外の関数と、単位でないものの呼び出しは、外部として数えるだけにする", () => {
    const { edges, unresolved, external } = single(`
import { missing } from "not-installed";
import { useEffect } from "react";
class Empty {}
function run() {
  missing(); missing.a.b(); useEffect(() => {}); [1].map(String); new Empty(); (() => {})();
  function inner() {}
  inner();
}
`);
    assert.deepEqual([edges, unresolved, external], [[], [], 7]);
  });

  test("呼び出し先を決められないものは、理由つきで未解決に残す", () => {
    const { edges, unresolved } = single(`
declare const anything: any;
declare const table: Record<string, () => void>;
declare function declared(): void;
function run(key: string) {
  anything();
  anything.call /* コメント */ (
    1, 2);
  table[key]();
  declared();
}
`);
    assert.deepEqual(edges, []);
    assert.deepEqual(unresolved, ["NO_VALUE_FLOW anything()", "RECEIVER_UNKNOWN anything.call ( 1, 2)", "DYNAMIC table[key]()", "NO_IMPLEMENTATION declared()"]);
  });

  test("未解決の呼び出しには、行と列と呼び出し元を付け、書いた順に並べる", () => {
    const graph = graphOf({ "b.ts": "export const f = (x: any) => {\n  x.a(); x.b();\n};\n", "a.ts": "export function g(x: any) { x.c(); }\n" });
    assert.deepEqual(unresolvedOf(graph), ["a.ts:1:29 RECEIVER_UNKNOWN x.c()", "b.ts:2:3 RECEIVER_UNKNOWN x.a()", "b.ts:2:10 RECEIVER_UNKNOWN x.b()"]);
    assert.deepEqual(graph.unresolved.map((u) => u.caller), ["a.ts#g", "b.ts#f", "b.ts#f"]);
  });
});

describe("実装へ広げる呼び出し", () => {
  test("インターフェースのメソッドは、実装したクラスと流れ込む値へ広げる", () => {
    const { edges } = single(`
interface Store { save(): void }
interface Named extends Store { name: string }
class Local implements Named { name = ""; save() {} }
class Child extends Local { save() {} }
class Arrow implements Store { save = () => {}; }
const memory: Store = { save: () => log() };
function log() {}
function run(store: Store) { store.save(); }
`);
    // クラスのプロパティに入れた関数は単位ではないので、単位でない関数としてたどる。
    assert.deepEqual(edges, ["(単位でない関数 7:31) → log", "run → (単位でない関数 6:39)", "run → (単位でない関数 7:31)", "run → Child.save", "run → Local.save"]);
  });

  test("abstract のメソッドと上書きされたメソッドは、子孫のクラスへ広げる", () => {
    const { edges, unresolved } = single(`
abstract class Base { abstract draw(): void; abstract never(): void; open() {} close() {} }
class A extends Base { draw() {} never(): never { throw 1; } open() {} }
class B extends A { draw() {} }
abstract class Alone { abstract run(): void }
function run(base: Base, alone: Alone) { base.draw(); base.open(); base.close(); alone.run(); }
`);
    assert.deepEqual(edges, ["run → A.draw", "run → A.open", "run → B.draw", "run → Base.close", "run → Base.open"]);
    assert.deepEqual(unresolved, ["NO_IMPLEMENTATION alone.run()"]);
  });

  test("部品に渡した関数は、渡した側つきの辺になる", () => {
    const { edges } = single(`
function Button({ onPress }: { onPress: () => void }) { onPress(); return null; }
function save() {}
function Page() { return <Button onPress={save} />; }
function Other() { return <Button onPress={() => { save(); }} />; }
`);
    assert.deepEqual(edges, [
      "Button → Other［Other＞Button］",
      "Button → save［Page＞Button］",
      "Other → Button",
      "Other → save",
      "Page → Button",
      "Page → save",
    ]);
  });

  test("引数・変数・代入・戻り値・条件式・展開を通った関数もたどる", () => {
    const { edges, unresolved } = single(`
import { useCallback } from "react";
type Handler = () => void;
const a = () => {}, b = () => {}, c = () => {}, d = () => {}, e = () => {}, f = () => {};
function pick(flag: boolean): Handler { return flag ? a : b; }
function call(handler: Handler, ...rest: Handler[]) { handler(); }
let later: Handler;
function setup() { later = useCallback(c, []); }
function Row(props: { onOpen: Handler; onClose?: Handler }) { props.onOpen(); props.onClose?.(); return null; }
function run(options: { onOpen: Handler }) {
  call(pick(true)); later();
  const fallback = d ?? e; fallback();
  return <Row {...options} onClose={f} />;
}
run({ onOpen: a });
`);
    const from = (caller: string) => edges.filter((x) => x.startsWith(`${caller} → `) && x.includes("［")).map((x) => x.split(" → ")[1]);
    assert.deepEqual(from("call"), ["a［pick］", "b［pick］"]);
    assert.deepEqual(from("Row"), ["f［run＞Row］"]);
    assert.deepEqual(from("run"), ["c［setup］", "d［run］", "e［run］"]);
    // run に渡した a は、モジュールの直下で渡していて渡した側が決まらないので、条件のない辺になる。
    assert.ok(edges.includes("Row → a"));
    assert.deepEqual(unresolved, []);
  });

  test("変数に入れた関数も、関数宣言と同じく、名前を書いたところが渡したものとする", () => {
    for (const declaration of ["const save = () => {};", "function save() {}"]) {
      const { edges } = single(`
${declaration}
function useActions() { return { save }; }
function Page() { const { save } = useActions(); save(); }
`);
      assert.deepEqual(edges, ["Page → save［useActions］", "Page → useActions"]);
    }
  });

  test("モジュールの直下のオブジェクトに書いた関数は、そのオブジェクトを使う単位が渡したものとする", () => {
    const graph = graphOf({
      "table.ts": "export interface Config { load: () => void }\nexport function useTable(config: Config) { config.load(); }\n",
      "users.ts": `
import { useTable } from "./table";
import type { Config } from "./table";
export function fetchUsers() {}
export const USERS: Config = { load: () => fetchUsers() };
export function Users() { useTable(USERS); }
`,
    });
    assert.deepEqual(edgesOf(graph), [
      "table.ts#useTable → users.ts#(単位でない関数 5:38)［users.ts#Users＞table.ts#useTable］",
      "users.ts#(単位でない関数 5:38) → users.ts#fetchUsers",
      "users.ts#Users → table.ts#useTable",
    ]);
    assert.deepEqual([...graph.inlineFunctions], ["users.ts#(単位でない関数 5:38)"]);
  });

  test("一部の出どころがわからなければ、見つかった分の辺を作ったうえで未解決に残す", () => {
    const { edges, unresolved } = single(`
function known() {}
declare const anything: any;
function call(handler: () => void, other: () => void) { handler(); other(); }
function run() { call(known, anything); call(anything, anything); }
`);
    assert.ok(edges.includes("call → known［run＞call］"));
    assert.deepEqual(unresolved, ["PARTIAL_FLOW handler()", "NO_VALUE_FLOW other()"]);
  });

  test("たどる深さと候補の数には上限がある", () => {
    const hops = Array.from({ length: 6 }, (_, i) => `function hop${i}(f: () => void) { ${i === 0 ? "f()" : `hop${i - 1}(f)`}; }`).join("\n");
    assert.deepEqual(single(`${hops}\nfunction target() {}\nfunction run() { hop4(target); }`).unresolved, []);
    assert.deepEqual(single(`${hops}\nfunction target() {}\nfunction run() { hop5(target); }`).unresolved, []);
    assert.deepEqual(single(`${hops}\nfunction hop6(f: () => void) { hop5(f); }\nfunction target() {}\nfunction run() { hop6(target); }`).unresolved, ["FLOW_LIMIT f()"]);
    const many = (n: number) => single(`${Array.from({ length: n }, (_, i) => `function f${i}() {}`).join("\n")}\nfunction call(f: () => void) { f(); }\nfunction run() { ${Array.from({ length: n }, (_, i) => `call(f${i});`).join(" ")} }`);
    assert.deepEqual(many(50).unresolved, []);
    assert.deepEqual(many(51).unresolved, ["FLOW_LIMIT f()"]);
    assert.ok(!many(51).edges.some((e) => e.startsWith("call → ")));
  });

  test("外部から来た関数は、未解決ではなく外部の呼び出しに数える", () => {
    const graph = graphOf({
      "types/store.d.ts": 'declare module "store" { export function useStore(): { go: () => void } }\n',
      "a.tsx": `
import { useState } from "react";
import { useStore } from "store";
function Page() { const [, setValue] = useState(1); const { go } = useStore(); setValue(2); go(); }
`,
    });
    assert.deepEqual([graph.edges, graph.unresolved, graph.externalCalls], [[], [], 4]);
  });

  test("除外したファイルの関数は、辺にせず外部に数える", () => {
    const files = {
      "gen/api.ts": "export function get() {}\nexport class Impl { run() {} }\nexport const handlers = { a: () => {} };\n",
      "a.ts": 'import { get, handlers } from "./gen/api";\nfunction call(f: () => void) { f(); }\nexport function run() { get(); call(get); handlers.a(); }\n',
    };
    const graph = graphOf(files, "gen/**");
    assert.deepEqual(edgesOf(graph), ["a.ts#run → a.ts#call"]);
    assert.deepEqual([graph.unresolved, graph.externalCalls], [[], 3]);
  });
});
