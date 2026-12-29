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
/** 構文木だけを見る、小さな問い合わせ。 */
import * as ts from "../compiler/ts.ts";
import { forEachToken } from "./lines.ts";

/** 値を変えない包み（括弧・`!`・`as`・`satisfies`・`<T>`）をはがした式。 */
export function unwrap(expression: ts.Expression): ts.Expression {
  let e = expression;
  while (ts.isParenthesizedExpression(e) || ts.isNonNullExpression(e) || ts.isAsExpression(e) || ts.isSatisfiesExpression(e) || ts.isTypeAssertion(e)) e = e.expression;
  return e;
}

export type FunctionWithBody = ts.FunctionLikeDeclaration & { body: ts.Node };

/** 本体のある関数・メソッド・コンストラクタ・アクセサか。 */
export function isFunctionWithBody(node: ts.Node): node is FunctionWithBody {
  return (
    (ts.isFunctionDeclaration(node) ||
      ts.isFunctionExpression(node) ||
      ts.isArrowFunction(node) ||
      ts.isMethodDeclaration(node) ||
      ts.isConstructorDeclaration(node) ||
      ts.isGetAccessorDeclaration(node) ||
      ts.isSetAccessorDeclaration(node)) &&
    node.body !== undefined
  );
}

export type ClassNode = ts.ClassDeclaration | ts.ClassExpression;

export function isClass(node: ts.Node): node is ClassNode {
  return ts.isClassDeclaration(node) || ts.isClassExpression(node);
}

export function hasModifier(node: ts.Node, kind: ts.SyntaxKind): boolean {
  return ts.canHaveModifiers(node) && (node.getModifiers() ?? []).some((m) => m.kind === kind);
}

/** 値を指す名前：識別子か、`a.b` の形。 */
export type NameExpression = ts.Identifier | ts.PropertyAccessExpression;

export function isNameExpression(node: ts.Node): node is NameExpression {
  return ts.isIdentifier(node) || ts.isPropertyAccessExpression(node);
}

/** 名前のうち、指すものを決める識別子（`a.b` の `b`）。 */
export function lastName(expression: NameExpression): ts.Identifier | ts.PrivateIdentifier {
  return ts.isIdentifier(expression) ? expression : expression.name;
}

/** 書いてあるとおりに決まる、プロパティの名前。計算して決まる名前と、分割代入の形は undefined。 */
export function staticName(name: ts.Node | undefined): string | undefined {
  if (!name) return undefined;
  if (ts.isIdentifier(name) || ts.isPrivateIdentifier(name) || ts.isStringLiteral(name) || ts.isNumericLiteral(name) || ts.isNoSubstitutionTemplateLiteral(name)) return name.text;
  return undefined;
}

export type ComponentTag = ts.JsxOpeningElement | ts.JsxSelfClosingElement;

/** 部品の要素の始まり（`<Page>`・`<Page />`）か。`div` のような組み込みの要素は含まない。 */
export function isComponentTag(node: ts.Node): node is ComponentTag {
  if (!ts.isJsxOpeningElement(node) && !ts.isJsxSelfClosingElement(node)) return false;
  const { tagName } = node;
  if (ts.isJsxNamespacedName(tagName)) return false;
  return !ts.isIdentifier(tagName) || !(/^[a-z]/.test(tagName.text) || tagName.text.includes("-"));
}

/** `import("./x")` の形か。 */
export function isDynamicImport(node: ts.Node): node is ts.CallExpression {
  return ts.isCallExpression(node) && node.expression.kind === ts.SyntaxKind.ImportKeyword;
}

/** JSX の属性の値として `{…}` に書いた式。 */
export function attributeExpression(node: ts.JsxAttribute): ts.Expression | undefined {
  return node.initializer && ts.isJsxExpression(node.initializer) ? node.initializer.expression : undefined;
}

/** 節を 1 行の文にする。字句の間の空白とコメントは、1 つの空白にまとめる。 */
export function oneLineText(node: ts.Node): string {
  const sourceFile = node.getSourceFile();
  let text = "";
  let previousEnd: number | undefined;
  forEachToken(node, sourceFile, (token) => {
    const start = token.getStart(sourceFile);
    if (token.end <= start) return;
    if (previousEnd !== undefined && start > previousEnd) text += " ";
    text += sourceFile.text.slice(start, token.end);
    previousEnd = token.end;
  });
  return text.replace(/\s+/g, " ").trim();
}
