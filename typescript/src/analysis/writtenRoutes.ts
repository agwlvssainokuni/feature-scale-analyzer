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
import type { Codebase } from "../source/codebase.ts";
import { isNameExpression, lastName, staticName, unwrap } from "../source/syntax.ts";
import { attempt } from "./declared.ts";

/** ルートのパスをそろえる：先頭の `/` は 1 つ、続いた `/` も 1 つにし、末尾の `/` は除く（根は `/`）。 */
export function normalizeRoutePath(path: string): string {
  return `/${path.split("/").filter((segment) => segment !== "").join("/")}`;
}

/** 定義に書いた 1 件のルート。 */
export interface WrittenRoute {
  /** まとまりの中での、親とつないだパス。path も index もないレイアウトのルートは undefined。 */
  path: string | undefined;
  /** ルートを書いた節（オブジェクトか `<Route>`）。 */
  node: ts.Node;
  element: ts.Expression | undefined;
  /** 使うときに読み込む画面（`lazy: () => import("./Users")`）。 */
  lazy: ts.Expression | undefined;
}

type JsxTag = ts.JsxElement | ts.JsxSelfClosingElement;

const ROUTER_FACTORIES = new Set(["createBrowserRouter", "createHashRouter", "createMemoryRouter"]);

export function isJsx(node: ts.Node): boolean {
  return ts.isJsxElement(node) || ts.isJsxSelfClosingElement(node) || ts.isJsxFragment(node);
}

function opening(element: JsxTag): ts.JsxOpeningElement | ts.JsxSelfClosingElement {
  return ts.isJsxElement(element) ? element.openingElement : element;
}

function hasTag(element: JsxTag, name: string): boolean {
  const { tagName } = opening(element);
  return isNameExpression(tagName) && lastName(tagName).text === name;
}

/** `<Routes>…</Routes>` か。 */
export function isRoutesElement(node: ts.Node): node is ts.JsxElement {
  return ts.isJsxElement(node) && hasTag(node, "Routes");
}

function literalText(expression: ts.Expression | undefined): string | undefined {
  return expression && (ts.isStringLiteral(expression) || ts.isNoSubstitutionTemplateLiteral(expression)) ? expression.text : undefined;
}

/**
 * React Router のルートの定義の読み取り。
 * その場に書いた値のほか、const の変数とオブジェクトのプロパティを通した値（別のファイルから取り込んだものを含む）も読む。
 * 引数や関数の戻り値のように、書いたとおりに決まらない値は読まない（推測でルートを作らない）。
 */
export class RouteReader {
  private readonly codebase: Codebase;

  constructor(codebase: Codebase) {
    this.codebase = codebase;
  }

  /** ルートのまとまり。鍵は、ルータを作る呼び出しか `<Routes>`。 */
  readGroups(): Map<ts.Node, WrittenRoute[]> {
    const groups = new Map<ts.Node, WrittenRoute[]>();
    const visit = (node: ts.Node): void => {
      const routes = isRoutesElement(node) ? this.readChildren(node, "") : ts.isCallExpression(node) ? this.readRouter(node) : [];
      if (routes.length > 0) groups.set(node, routes);
      node.forEachChild(visit);
    };
    for (const { sourceFile } of this.codebase.parsed) sourceFile.forEachChild(visit);
    return groups;
  }

  /** 名前の式を、その値を書いた式までたどる。決まらなければ、たどれたところまでの式。 */
  valueOf(expression: ts.Expression): ts.Expression {
    const visited = new Set<ts.Node>();
    let e = unwrap(expression);
    while (isNameExpression(e) && !visited.has(e)) {
      visited.add(e);
      const name = lastName(e);
      const next = attempt(() => assignedValue(this.codebase.declarationsAt(name)));
      if (!next || !this.codebase.fileOf(next)) break;
      e = unwrap(next);
    }
    return e;
  }

  private readRouter(call: ts.CallExpression): WrittenRoute[] {
    const { expression, arguments: args } = call;
    const isFactory = isNameExpression(expression) && ROUTER_FACTORIES.has(lastName(expression).text);
    return isFactory && args[0] ? this.readArray(args[0], "", []) : [];
  }

  /** オブジェクトの配列。outer は読んでいる途中の配列（互いを含む配列で止まるため）。 */
  private readArray(expression: ts.Expression, parent: string, outer: readonly ts.Node[]): WrittenRoute[] {
    const array = this.valueOf(expression);
    if (!ts.isArrayLiteralExpression(array) || outer.includes(array)) return [];
    const inside = [...outer, array];
    return array.elements.flatMap((item) => {
      if (ts.isSpreadElement(item)) return this.readArray(item.expression, parent, inside);
      const object = this.valueOf(item);
      if (!ts.isObjectLiteralExpression(object)) return [];
      const field = (name: string): ts.Expression | undefined => {
        const property = object.properties.findLast((p) => (ts.isPropertyAssignment(p) || ts.isShorthandPropertyAssignment(p)) && !ts.isNumericLiteral(p.name) && staticName(p.name) === name);
        if (!property) return undefined;
        return this.valueOf(ts.isPropertyAssignment(property) ? property.initializer : ((property as ts.ShorthandPropertyAssignment).name as ts.Identifier));
      };
      const path = ownPath(parent, literalText(field("path")), field("index")?.kind === ts.SyntaxKind.TrueKeyword);
      const children = field("children");
      return [{ path, node: object, element: field("element"), lazy: field("lazy") }, ...(children ? this.readArray(children, path ?? parent, inside) : [])];
    });
  }

  /** `<Routes>` と `<Route>` の中の `<Route>`。 */
  private readChildren(element: ts.JsxElement, parent: string): WrittenRoute[] {
    return element.children.flatMap((child) => this.elementsIn(child)).flatMap((route) => {
      if (!hasTag(route, "Route")) return [];
      const attribute = (name: string) =>
        opening(route).attributes.properties.find((a): a is ts.JsxAttribute => ts.isJsxAttribute(a) && ts.isIdentifier(a.name) && a.name.text === name);
      const field = (name: string): ts.Expression | undefined => {
        const value = attribute(name)?.initializer;
        if (value && ts.isStringLiteral(value)) return value;
        return value && ts.isJsxExpression(value) && value.expression ? this.valueOf(value.expression) : undefined;
      };
      const index = attribute("index");
      const isIndex = index !== undefined && (index.initializer === undefined || field("index")?.kind === ts.SyntaxKind.TrueKeyword);
      const path = ownPath(parent, literalText(field("path")), isIndex);
      return [{ path, node: route, element: field("element"), lazy: field("lazy") }, ...(ts.isJsxElement(route) ? this.readChildren(route, path ?? parent) : [])];
    });
  }

  /** 子として置いた要素。フラグメントの中、`{DEV && <Route … />}` のような条件式、変数で置いたものを含む。 */
  private elementsIn(node: ts.Node): JsxTag[] {
    if (ts.isJsxElement(node) || ts.isJsxSelfClosingElement(node)) return [node];
    if (ts.isJsxFragment(node)) return node.children.flatMap((child) => this.elementsIn(child));
    if (ts.isJsxExpression(node)) return node.expression ? this.elementsIn(this.valueOf(node.expression)) : [];
    if (ts.isParenthesizedExpression(node)) return this.elementsIn(node.expression);
    if (ts.isConditionalExpression(node)) return [...this.elementsIn(node.whenTrue), ...this.elementsIn(node.whenFalse)];
    if (ts.isBinaryExpression(node)) return [...this.elementsIn(node.left), ...this.elementsIn(node.right)];
    return [];
  }
}

/** index のルートは親のパス、path のあるルートは親とつないだパスになる。 */
function ownPath(parent: string, path: string | undefined, isIndex: boolean): string | undefined {
  if (isIndex) return normalizeRoutePath(parent);
  return path === undefined ? undefined : normalizeRoutePath(`${parent}/${path}`);
}

/** 宣言に書いてある値。1 つに決まらないもの（let の変数や、宣言が複数あるもの）は undefined。 */
function assignedValue([declaration, another]: readonly ts.Declaration[]): ts.Expression | undefined {
  if (!declaration || another) return undefined;
  if (ts.isVariableDeclaration(declaration)) {
    const isConst = (declaration.parent.flags & ts.NodeFlags.Const) !== 0;
    return isConst && ts.isIdentifier(declaration.name) ? declaration.initializer : undefined;
  }
  if (ts.isPropertyAssignment(declaration)) return declaration.initializer;
  if (ts.isShorthandPropertyAssignment(declaration)) return declaration.name as ts.Identifier;
  return ts.isExportAssignment(declaration) ? declaration.expression : undefined;
}
