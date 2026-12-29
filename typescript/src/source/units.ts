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
import type { Span } from "./lines.ts";
import { hasModifier, isFunctionWithBody, unwrap } from "./syntax.ts";

/** ファイルの最上位にある、名前で呼べる関数。行の持ち主になる。 */
export interface FoundUnit extends Span {
  /** ファイルの中での名前（`load`・`Cart.add`・`Cart.get:total` など）。 */
  name: string;
  /** この単位を指す宣言。記号の宣言と、関数の式の両方を含む。 */
  declarations: ts.Node[];
  /** クラスのメンバーなら、そのクラスと、クラスの中での名前。 */
  member?: { of: ts.ClassDeclaration; key: string };
}

/** ファイルの単位を、書いた順に集める。 */
export function findUnits(sourceFile: ts.SourceFile): FoundUnit[] {
  const react = new ReactNames(sourceFile);
  const units: FoundUnit[] = withOverloads(sourceFile.statements, (st) => (ts.isFunctionDeclaration(st) ? (st.name?.text ?? "default") : undefined)).map(
    ({ key, declarations }) => ({ name: key, declarations, ...spanOf(declarations) }),
  );
  for (const statement of sourceFile.statements) {
    if (ts.isVariableStatement(statement)) {
      const { declarations } = statement.declarationList;
      for (const declaration of declarations) {
        const fn = ts.isIdentifier(declaration.name) && declaration.initializer && react.functionIn(declaration.initializer);
        // 1 つの文に 1 つの変数だけなら、`export const` なども含めた文の全体を単位の範囲にする。
        if (fn) units.push({ name: (declaration.name as ts.Identifier).text, declarations: [declaration, fn], ...spanOf([declarations.length === 1 ? statement : declaration]) });
      }
    } else if (ts.isExportAssignment(statement) && !statement.isExportEquals) {
      const fn = react.functionIn(statement.expression);
      if (!fn) continue;
      const name = ts.isFunctionExpression(fn) ? fn.name?.text : undefined;
      // 関数の式の名前はその式の中だけのものなので、最上位に同じ名前の関数があってもよい。そのときは名前を使わない。
      units.push({ name: name === undefined || units.some((u) => u.name === name) ? "default" : name, declarations: [statement, fn], ...spanOf([statement]) });
    } else if (ts.isClassDeclaration(statement)) {
      const className = statement.name?.text ?? "default";
      for (const { key, declarations } of withOverloads(statement.members, memberKey)) {
        units.push({ name: `${className}.${key}`, declarations, member: { of: statement, key }, ...spanOf(declarations) });
      }
    }
  }
  return units;
}

function spanOf(nodes: readonly ts.Node[]): Span {
  return { start: nodes[0]!.getStart(), end: nodes.at(-1)!.end };
}

/**
 * 本体のある宣言を、すぐ前に並ぶ同じ名前のオーバーロードのシグネチャとまとめる。
 * 本体がないまま終わる宣言（`declare` や `abstract`）は、実行されるものがないので数えない。
 */
function withOverloads(nodes: Iterable<ts.Node>, keyOf: (node: ts.Node) => string | undefined): { key: string; declarations: ts.Node[] }[] {
  const found: { key: string; declarations: ts.Node[] }[] = [];
  let current: { key: string; declarations: ts.Node[] } | undefined;
  for (const node of nodes) {
    const key = keyOf(node);
    if (key === undefined) {
      current = undefined;
      continue;
    }
    if (current?.key !== key) current = { key, declarations: [] };
    current.declarations.push(node);
    if (isFunctionWithBody(node)) {
      found.push(current);
      current = undefined;
    }
  }
  return found;
}

/** クラスのメンバーの、クラスの中での名前。関数でないメンバーは undefined。 */
function memberKey(member: ts.Node): string | undefined {
  if (ts.isConstructorDeclaration(member)) return "constructor";
  const accessor = ts.isGetAccessorDeclaration(member) ? "get:" : ts.isSetAccessorDeclaration(member) ? "set:" : "";
  if (!accessor && !ts.isMethodDeclaration(member)) return undefined;
  const { name } = member as ts.MethodDeclaration | ts.AccessorDeclaration;
  return `${hasModifier(member, ts.SyntaxKind.StaticKeyword) ? "static:" : ""}${accessor}${memberName(name)}`;
}

/** シグネチャには空白を含めないので、名前の中の空白は `_` に、計算した名前の式の空白は詰める。 */
function memberName(name: ts.PropertyName): string {
  if (ts.isIdentifier(name) || ts.isPrivateIdentifier(name)) return name.text;
  if (ts.isStringLiteral(name) || ts.isNumericLiteral(name) || ts.isNoSubstitutionTemplateLiteral(name)) return name.text.replace(/\s+/g, "_");
  return name.getText().replace(/\s+/g, "");
}

/** react から取り込んだ `memo` と `forwardRef` の、このファイルでの名前。 */
class ReactNames {
  private readonly wrappers = new Set<string>();
  /** `React.memo` の `React`。 */
  private readonly modules = new Set<string>();

  constructor(sourceFile: ts.SourceFile) {
    for (const statement of sourceFile.statements) {
      if (!ts.isImportDeclaration(statement) || !ts.isStringLiteral(statement.moduleSpecifier) || statement.moduleSpecifier.text !== "react") continue;
      const { importClause } = statement;
      if (importClause?.name) this.modules.add(importClause.name.text);
      const bindings = importClause?.namedBindings;
      if (bindings && ts.isNamespaceImport(bindings)) this.modules.add(bindings.name.text);
      else if (bindings && ts.isNamedImports(bindings)) {
        for (const { name, propertyName } of bindings.elements) if (isWrapperName((propertyName ?? name).text)) this.wrappers.add(name.text);
      }
    }
  }

  /** 式がそのまま関数か、`memo`・`forwardRef` で包んだ関数なら、その関数。 */
  functionIn(expression: ts.Expression): ts.FunctionExpression | ts.ArrowFunction | undefined {
    const e = unwrap(expression);
    if (ts.isFunctionExpression(e) || ts.isArrowFunction(e)) return e;
    const wrapped = ts.isCallExpression(e) && this.isWrapper(e.expression) ? e.arguments[0] : undefined;
    return wrapped && this.functionIn(wrapped);
  }

  private isWrapper(callee: ts.Expression): boolean {
    if (ts.isIdentifier(callee)) return this.wrappers.has(callee.text);
    return ts.isPropertyAccessExpression(callee) && ts.isIdentifier(callee.expression) && this.modules.has(callee.expression.text) && isWrapperName(callee.name.text);
  }
}

function isWrapperName(name: string): boolean {
  return name === "memo" || name === "forwardRef";
}
