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
import * as ts from "../compiler/ts.ts";
import { append, compareText } from "../core/text.ts";
import type { Codebase, Unit } from "../source/codebase.ts";
import { attributeExpression, isComponentTag, isNameExpression, lastName, oneLineText } from "../source/syntax.ts";
import { asUnit, attempt } from "./declared.ts";
import type { DeclaredCallees } from "./declared.ts";
import { RouteReader, isJsx, isRoutesElement, normalizeRoutePath } from "./writtenRoutes.ts";
import type { WrittenRoute } from "./writtenRoutes.ts";

/** 読み取ったルート。レイアウトのルート（path も index もないもの）は含まない。 */
export interface Route {
  /** 根からのパス。 */
  path: string;
  /** 書いてあるファイルと行。 */
  relativePath: string;
  line: number;
  /** 画面を描く単位。画面を包む部品と、包まれた画面の両方を含む。 */
  units: Unit[];
  /** そのうち、中に別の要素を書いて包む部品（`<ProtectedRoute>` など）。 */
  wrappers: Unit[];
  /** ソースにあるのに単位でない部品（別の関数で作った部品など）のタグ。 */
  otherTags: string[];
  /** 部品のどれかが除外したファイルにあれば、その相対パス。 */
  excludedFile: string | undefined;
}

export interface RouteTable {
  /** パス・ファイル・行の順。 */
  routes: Route[];
  /** ルートの element に書いた要素。呼び出しのグラフでは数えない。 */
  elements: ReadonlySet<ts.Node>;
}

export function readRoutes(codebase: Codebase, declared: DeclaredCallees): RouteTable {
  return new RouteCollector(codebase, declared).collect();
}

class RouteCollector {
  private readonly codebase: Codebase;
  private readonly declared: DeclaredCallees;
  private readonly reader: RouteReader;
  private readonly groups: ReadonlyMap<ts.Node, readonly WrittenRoute[]>;
  private readonly elements = new Set<ts.Node>();
  private readonly routes: Route[] = [];
  /** 単位ごとの、部品や関数を使う節（ルートの element の中は、そのルートのものなので除く）。 */
  private readonly usesByUnit = new Map<Unit, ts.Node[]>();
  private readonly indexedFiles = new Set<string>();

  constructor(codebase: Codebase, declared: DeclaredCallees) {
    this.codebase = codebase;
    this.declared = declared;
    this.reader = new RouteReader(codebase);
    this.groups = this.reader.readGroups();
  }

  collect(): RouteTable {
    for (const { element } of [...this.groups.values()].flat()) {
      if (!element) continue;
      this.elements.add(element);
      this.walkElement(element, (node) => {
        if (isJsx(node)) this.elements.add(node);
      });
    }
    this.placeGroups();
    this.routes.sort((a, b) => compareText(a.path, b.path) || compareText(a.relativePath, b.relativePath) || a.line - b.line);
    return { routes: this.routes, elements: this.elements };
  }

  /**
   * まとまりを根に置く。末尾が `*` のルート（`/admin/*`）の画面の中に `<Routes>` があれば、そのまとまりは
   * 根ではなくそのルートの下に置く。
   */
  private placeGroups(): void {
    const nested = new Map<WrittenRoute, ts.Node[]>();
    if (this.groups.size > 1) {
      for (const [group, routes] of this.groups) {
        for (const route of routes) {
          if (route.path?.endsWith("/*")) nested.set(route, [...this.groupsInScreen(route)].filter((g) => g !== group));
        }
      }
    }
    const placed = new Set<ts.Node>();
    const known = new Map<ts.Node, string[]>();
    const place = (group: ts.Node, base: string, outer: readonly ts.Node[]): void => {
      placed.add(group);
      const inside = [...outer, group];
      for (const route of this.groups.get(group)!) {
        if (route.path === undefined) continue;
        const path = normalizeRoutePath(`${base}/${route.path}`);
        // 同じ配列を 2 か所で使っても、同じパスのルートは 1 度だけ数える。
        if (!known.get(route.node)?.includes(path)) this.routes.push(this.routeAt(path, route));
        append(known, route.node, path);
        for (const inner of nested.get(route) ?? []) if (!inside.includes(inner)) place(inner, path.slice(0, -"/*".length), inside);
      }
    };
    const inner = new Set([...nested.values()].flat());
    for (const group of this.groups.keys()) if (!inner.has(group)) place(group, "", []);
    // 互いを描くまとまりだけで輪になっていれば根が決まらないので、そのまま根に置く。
    for (const group of this.groups.keys()) if (!placed.has(group)) place(group, "", []);
  }

  private routeAt(path: string, { node, element, lazy }: WrittenRoute): Route {
    const { relativePath, table } = this.codebase.fileOf(node)!;
    const units = new Set<Unit>();
    const wrappers = new Set<Unit>();
    const otherTags = new Set<string>();
    let excludedFile: string | undefined;
    if (element) {
      this.walkElement(element, (part, inAttribute) => {
        const used = this.unitsUsedBy(part);
        for (const unit of used) {
          units.add(unit);
          if (ts.isJsxOpeningElement(part)) wrappers.add(unit);
        }
        // 属性に書いた部品（読み込み中の表示など）は画面ではないので、単位でなくても知らせない。
        if (used.length > 0 || inAttribute || !isComponentTag(part)) return;
        const declarations = this.declarationsOfTag(part.tagName);
        excludedFile ??= this.excludedFileAmong([...declarations, ...this.declared.lazy.loadedBy(declarations)]);
        if (declarations.some((d) => this.codebase.originOf(d) === "SOURCE")) otherTags.add(oneLineText(part.tagName));
      });
    }
    if (lazy) {
      const loaded = this.declared.lazy.exportLoadedBy(lazy, "Component");
      const unit = asUnit(this.declared.judge(loaded, "JSX"));
      if (unit) units.add(unit);
      else excludedFile ??= this.excludedFileAmong(loaded);
    }
    return { path, relativePath, line: table.lineAt(node.getStart()), units: [...units], wrappers: [...wrappers], otherTags: [...otherTags], excludedFile };
  }

  private declarationsOfTag(tag: ts.JsxTagNameExpression): ts.Declaration[] {
    return (isNameExpression(tag) && attempt(() => this.codebase.declarationsAt(lastName(tag)))) || [];
  }

  private excludedFileAmong(declarations: readonly ts.Declaration[]): string | undefined {
    return declarations.map((d) => this.codebase.excludedPathOf(d)).find((path) => path !== undefined);
  }

  /** element の式の節を、書いた順に訪ねる。変数で置いた要素（`{page}`）の中も訪ね、入れ子の `<Routes>` の中は訪ねない。 */
  private walkElement(element: ts.Expression, visit: (node: ts.Node, inAttribute: boolean) => void): void {
    const visited = new Set<ts.Node>();
    const walk = (node: ts.Node, inAttribute: boolean): void => {
      if (visited.has(node)) return;
      visited.add(node);
      visit(node, inAttribute);
      if (isRoutesElement(node)) return;
      const inside = inAttribute || ts.isJsxAttributes(node);
      const placed = ts.isJsxExpression(node) && node.expression && this.reader.valueOf(node.expression);
      if (placed && isJsx(placed)) walk(placed, inside);
      else node.forEachChild((child) => walk(child, inside));
    };
    walk(element, false);
  }

  /** 節そのもの（中の節は含まない）が使う単位。呼び出しのグラフと同じものを数える。 */
  private unitsUsedBy(node: ts.Node): Unit[] {
    const used: (Unit | undefined)[] = [];
    if (isComponentTag(node)) used.push(this.declared.unitCalledBy(node.tagName, "JSX"));
    else if (ts.isCallExpression(node) || ts.isNewExpression(node)) {
      used.push(this.declared.unitCalledBy(node.expression, ts.isNewExpression(node) ? "NEW" : "CALL"));
      for (const argument of node.arguments ?? []) used.push(this.declared.unitNamedBy(argument));
    } else if (ts.isJsxAttribute(node)) {
      const value = attributeExpression(node);
      if (value) used.push(this.declared.unitNamedBy(value));
    }
    return used.filter((unit) => unit !== undefined);
  }

  /** ルートの画面と、画面が使う部品をたどって見つかる `<Routes>` のまとまり。 */
  private groupsInScreen({ element, lazy }: WrittenRoute): Set<ts.Node> {
    const found = new Set<ts.Node>();
    const units = new Set<Unit>();
    const use = (node: ts.Node): void => {
      if (isRoutesElement(node) && this.groups.has(node)) found.add(node);
      for (const unit of this.unitsUsedBy(node)) units.add(unit);
    };
    if (element) this.walkElement(element, use);
    const loaded = lazy && asUnit(this.declared.judge(this.declared.lazy.exportLoadedBy(lazy, "Component"), "JSX"));
    if (loaded) units.add(loaded);
    // 回している間に足した単位も回るので、部品が使う部品もたどれる。
    for (const unit of units) this.usesIn(unit).forEach(use);
    return found;
  }

  private usesIn(unit: Unit): readonly ts.Node[] {
    if (!this.indexedFiles.has(unit.relativePath)) {
      this.indexedFiles.add(unit.relativePath);
      const collect = (node: ts.Node): void => {
        if (this.elements.has(node)) return;
        if (isRoutesElement(node) || isComponentTag(node) || ts.isCallExpression(node) || ts.isNewExpression(node) || ts.isJsxAttribute(node)) {
          const owner = this.codebase.unitAround(node);
          if (owner) append(this.usesByUnit, owner, node);
        }
        node.forEachChild(collect);
      };
      this.codebase.parsed.find((f) => f.relativePath === unit.relativePath)?.sourceFile.forEachChild(collect);
    }
    return this.usesByUnit.get(unit) ?? [];
  }
}
