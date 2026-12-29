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
import { append } from "../core/text.ts";
import type { Codebase } from "../source/codebase.ts";
import { isDynamicImport, isFunctionWithBody, isNameExpression, lastName, staticName, unwrap } from "../source/syntax.ts";
import { attempt } from "./declared.ts";

/**
 * 受け口へ流れ込む値の 1 つ。
 * - VALUE：値の式。オブジェクトのメソッドと省略記法（`{ save }`）は、その節。
 * - MEMBER：展開した値（`{...props}`）の、name という名前のメンバー。
 * - ELEMENT：配列の分割代入（`const [a] = values`）の、分割する値。要素の 1 つ 1 つは区別できない。
 */
export type Inflow = { kind: "VALUE"; node: ts.Node } | { kind: "MEMBER"; node: ts.Expression; name: string } | { kind: "ELEMENT"; node: ts.Expression };

const ASSIGNMENTS: ReadonlySet<ts.SyntaxKind> = new Set([
  ts.SyntaxKind.EqualsToken,
  ts.SyntaxKind.QuestionQuestionEqualsToken,
  ts.SyntaxKind.BarBarEqualsToken,
  ts.SyntaxKind.AmpersandAmpersandEqualsToken,
]);

/**
 * 値の受け口と、そこへ流れ込む値の索引。
 * 受け口は、仮引数・変数・プロパティ・型のメンバーなどの宣言と、関数（その戻り値の受け口）。
 * 受け口にするのは、計測するファイルか除外したファイルにある宣言だけ。流れ込む値は、計測するファイルから集める。
 */
export class Inflows {
  private readonly codebase: Codebase;
  private readonly checker: ts.Checker;
  private readonly bySlot = new Map<ts.Node, Inflow[]>();
  private readonly arrayElements: { element: ts.BindingElement; source: ts.Expression }[] = [];

  constructor(codebase: Codebase) {
    this.codebase = codebase;
    this.checker = codebase.checker;
    const visit = (node: ts.Node): void => {
      // 型チェッカーが答えられなければ、その節から流れ込む値だけをあきらめる。
      attempt(() => this.collect(node));
      node.forEachChild(visit);
    };
    for (const { sourceFile } of codebase.parsed) sourceFile.forEachChild(visit);
    // 配列から来る値はどの要素か決められないので、既定値や代入で流れ込む値があれば、そちらだけを見る。
    for (const { element, source } of this.arrayElements) if (this.into(element).length === 0) this.add(element, { kind: "ELEMENT", node: source });
  }

  /** 受け口へ流れ込む値。 */
  into(slot: ts.Node): readonly Inflow[] {
    return this.bySlot.get(slot) ?? [];
  }

  /** 型の、name という名前のメンバーの宣言。ユニオンなら、それぞれの型から集める。 */
  membersOf(type: ts.Type | undefined, name: string): ts.Declaration[] {
    if (!type) return [];
    const types = ts.isUnionType(type) ? type.getTypes() : [type];
    return [...new Set(types.flatMap((t) => (t.getProperty(name)?.declarations ?? []).map((handle) => handle.resolve())))].filter((d) => d !== undefined);
  }

  private add(slot: ts.Node, inflow: Inflow): void {
    if (this.codebase.originOf(slot) !== "OUTSIDE") append(this.bySlot, slot, inflow);
  }

  private addValue(slot: ts.Node, node: ts.Node): void {
    this.add(slot, { kind: "VALUE", node });
  }

  private collect(node: ts.Node): void {
    if (ts.isCallExpression(node) || ts.isNewExpression(node)) {
      if (!isDynamicImport(node)) this.collectArguments(node);
    } else if (ts.isJsxAttribute(node)) {
      const { initializer } = node;
      const value = initializer && ts.isJsxExpression(initializer) ? initializer.expression : initializer;
      if (value && ts.isIdentifier(node.name)) {
        for (const member of this.membersOf(this.checker.getContextualType(node.parent as ts.JsxAttributes), node.name.text)) this.addValue(member, value);
      }
    } else if (ts.isJsxSpreadAttribute(node)) {
      this.collectSpread(this.checker.getContextualType(node.parent as ts.JsxAttributes), node.expression);
    } else if (ts.isObjectLiteralExpression(node)) {
      this.collectObject(node);
    } else if (ts.isVariableDeclaration(node)) {
      if (!node.initializer) return;
      if (ts.isIdentifier(node.name)) this.addValue(node, node.initializer);
      else if (ts.isArrayBindingPattern(node.name)) this.collectArrayElements(node.name, node.initializer);
    } else if (ts.isBindingElement(node) || ts.isParameterDeclaration(node)) {
      if (node.initializer && node.name && ts.isIdentifier(node.name)) this.addValue(node, node.initializer);
    } else if (ts.isPropertyDeclaration(node)) {
      if (node.initializer) this.addValue(node, node.initializer);
    } else if (ts.isBinaryExpression(node)) {
      if (!ASSIGNMENTS.has(node.operatorToken.kind)) return;
      const target = unwrap(node.left);
      if (isNameExpression(target)) for (const declaration of this.codebase.declarationsAt(lastName(target))) this.addValue(declaration, node.right);
    } else if (ts.isReturnStatement(node)) {
      const fn = node.expression && ts.findAncestor(node.parent, ts.isFunctionLike);
      if (fn && isFunctionWithBody(fn)) this.addValue(fn, node.expression!);
    } else if (ts.isArrowFunction(node)) {
      if (!ts.isBlock(node.body)) this.addValue(node, node.body);
    }
  }

  /** 実引数から仮引数へ。 */
  private collectArguments(call: ts.CallExpression | ts.NewExpression): void {
    const args = call.arguments ?? [];
    if (args.length === 0) return;
    const declaration = this.checker.getResolvedSignature(call)?.declaration?.resolve();
    if (!declaration || !ts.isFunctionLike(declaration) || ts.isJSDocSignature(declaration)) return;
    for (const parameters of this.parameterLists(declaration)) {
      const last = parameters.at(-1);
      if (!last) continue;
      for (const [i, arg] of args.entries()) {
        if (ts.isSpreadElement(arg)) {
          // 何番目に当たるかわからないので、その位置から後のすべてへ、中身のわからない値として流す。
          for (const parameter of parameters.slice(Math.min(i, parameters.length - 1))) this.addValue(parameter, arg);
          continue;
        }
        const parameter = parameters[i] ?? (last.dotDotDotToken ? last : undefined);
        // 分割代入で受ける仮引数は、渡したオブジェクトのプロパティから型のメンバーへの流れでたどる。
        if (parameter && ts.isIdentifier(parameter.name)) this.addValue(parameter, arg);
      }
    }
  }

  /** 仮引数の並び。オーバーロードのシグネチャを呼んでいれば、実装の並びも加える。 */
  private parameterLists(declaration: ts.SignatureDeclaration): (readonly ts.ParameterDeclaration[])[] {
    const lists: (readonly ts.ParameterDeclaration[])[] = [declaration.parameters];
    if ((ts.isFunctionDeclaration(declaration) || ts.isMethodDeclaration(declaration)) && !declaration.body && declaration.name) {
      for (const other of this.codebase.declarationsAt(declaration.name)) {
        if ((ts.isFunctionDeclaration(other) || ts.isMethodDeclaration(other)) && other.body) lists.push(other.parameters);
      }
    }
    return lists;
  }

  /** オブジェクトのプロパティから、受け取る側の型の同じ名前のメンバーと、プロパティそのものへ。 */
  private collectObject(object: ts.ObjectLiteralExpression): void {
    const expected = this.checker.getContextualType(object);
    for (const property of object.properties) {
      if (ts.isSpreadAssignment(property)) {
        this.collectSpread(expected, property.expression);
        continue;
      }
      const name = staticName(property.name);
      const value = ts.isPropertyAssignment(property) ? property.initializer : ts.isShorthandPropertyAssignment(property) || ts.isMethodDeclaration(property) ? property : undefined;
      if (name === undefined || !value) continue;
      for (const member of this.membersOf(expected, name)) this.addValue(member, value);
      if (!ts.isMethodDeclaration(property)) this.addValue(property, value);
    }
  }

  /** 展開した値のメンバーから、受け取る側の型の同じ名前のメンバーへ。 */
  private collectSpread(expected: ts.Type | undefined, spread: ts.Expression): void {
    if (!expected || this.codebase.isAny(spread)) return;
    for (const { name } of this.checker.getTypeAtLocation(spread).getProperties()) {
      for (const member of this.membersOf(expected, name)) this.add(member, { kind: "MEMBER", node: spread, name });
    }
  }

  /** 配列の分割代入の要素（入れ子を含む）。残りをまとめて受ける要素は、配列そのものなので数えない。 */
  private collectArrayElements(pattern: ts.ArrayBindingPattern, source: ts.Expression): void {
    for (const element of pattern.elements) {
      if (!ts.isBindingElement(element) || !element.name) continue;
      if (ts.isArrayBindingPattern(element.name)) this.collectArrayElements(element.name, source);
      else if (ts.isIdentifier(element.name) && !element.dotDotDotToken) this.arrayElements.push({ element, source });
    }
  }
}
