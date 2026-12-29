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
import { isDynamicImport, isNameExpression, lastName, unwrap } from "../source/syntax.ts";

/**
 * 使うときに読み込む部品（`lazy(() => import("./Page"))`）の、読み込む先。
 * 再読み込みを足すなど、`lazy` を自前の関数で包むこともあるので、呼ぶ関数の名前は問わない。
 * `import()` をする関数を渡していることで見分ける。
 */
export class LazyComponents {
  private readonly codebase: Codebase;
  private readonly known = new Map<ts.Node, ts.Declaration[]>();

  constructor(codebase: Codebase) {
    this.codebase = codebase;
  }

  /** `const Page = lazy(…)` や `{ Page: lazy(…) }` の宣言なら、読み込む先の部品の宣言。それ以外は空。 */
  loadedBy(declarations: readonly ts.Declaration[]): ts.Declaration[] {
    const [declaration, another] = declarations;
    if (!declaration || another || !(ts.isVariableDeclaration(declaration) || ts.isPropertyAssignment(declaration))) return [];
    if (!declaration.initializer || this.codebase.originOf(declaration) !== "SOURCE") return [];
    let loaded = this.known.get(declaration);
    if (!loaded) {
      loaded = loadersIn(declaration.initializer).flatMap((loader) => this.exportLoadedBy(loader, "default"));
      this.known.set(declaration, loaded);
    }
    return loaded;
  }

  /**
   * 読み込む関数（`() => import("./Page")`）が渡す、name という名前のエクスポートの宣言。
   * `({ default: m.Page })` のように選び直していれば、選んだものの宣言。
   */
  exportLoadedBy(loader: ts.Node, name: string): ts.Declaration[] {
    const modules: ts.Expression[] = [];
    const chosen: ts.Expression[] = [];
    const visit = (node: ts.Node): void => {
      if (isDynamicImport(node) && node.arguments[0]) modules.push(node.arguments[0]);
      if ((ts.isPropertyAssignment(node) || ts.isShorthandPropertyAssignment(node)) && (ts.isIdentifier(node.name) || ts.isStringLiteral(node.name)) && node.name.text === name) {
        chosen.push(ts.isPropertyAssignment(node) ? unwrap(node.initializer) : (node.name as ts.Identifier));
      }
      node.forEachChild(visit);
    };
    visit(loader);
    const exported = (exportName: string) => modules.flatMap((specifier) => this.codebase.exportedDeclarations(specifier, exportName));
    try {
      if (modules.length === 0) return [];
      if (chosen.length === 0) return exported(name);
      return chosen.flatMap((expression) => {
        const declarations = isNameExpression(expression) ? this.codebase.declarationsAt(lastName(expression)) : [];
        const [declaration] = declarations;
        if (!declaration || !ts.isBindingElement(declaration)) return declarations;
        // `({ Page }) => ({ default: Page })` は、読み込んだモジュールを分割代入で受けている。
        const source = declaration.propertyName ?? declaration.name;
        return source && ts.isIdentifier(source) ? exported(source.text) : [];
      });
    } catch {
      return [];
    }
  }
}

/** 式の値を作る呼び出しに渡した関数。条件で分けていれば、どちらの側も見る。 */
function loadersIn(expression: ts.Expression): ts.Node[] {
  const e = unwrap(expression);
  if (ts.isConditionalExpression(e)) return [...loadersIn(e.whenTrue), ...loadersIn(e.whenFalse)];
  if (ts.isBinaryExpression(e)) return [...loadersIn(e.left), ...loadersIn(e.right)];
  if (ts.isCallExpression(e)) return e.arguments.flatMap((a) => (ts.isArrowFunction(a) || ts.isFunctionExpression(a) ? [a] : loadersIn(a)));
  return [];
}
