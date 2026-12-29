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
import type { Codebase, Unit } from "../source/codebase.ts";
import { hasModifier, isClass, isNameExpression, lastName, unwrap } from "../source/syntax.ts";
import { LazyComponents } from "./lazy.ts";

/** 呼び方。`<Page />` は、部品がクラスなら render を呼ぶ。 */
export type CallMode = "CALL" | "NEW" | "JSX";

/** 宣言から決まる呼び出し先。EXTERNAL は、単位でないもの（ソースの外の関数や、関数の中の関数など）。 */
export type Verdict = Unit | "EXTERNAL" | "NO_IMPLEMENTATION" | "AMBIGUOUS";

/** 値の受け渡しをたどる深さの上限。値が自分自身に戻る形でも止まるようにする。 */
export const PASSING_LIMIT = 5;

/** 名前の指す宣言だけを見て決める呼び出し先。 */
export class DeclaredCallees {
  readonly lazy: LazyComponents;
  private readonly codebase: Codebase;

  constructor(codebase: Codebase) {
    this.codebase = codebase;
    this.lazy = new LazyComponents(codebase);
  }

  /** 1 つの宣言の指す呼び出し先。 */
  verdictOf(declaration: ts.Node, mode: CallMode): Verdict {
    if (this.codebase.originOf(declaration) !== "SOURCE") return "EXTERNAL";
    const unit = this.codebase.unitOf(declaration);
    if (unit) return unit;
    if (isClass(declaration)) return this.classUnit(declaration, mode) ?? "EXTERNAL";
    return hasNoImplementation(declaration) ? "NO_IMPLEMENTATION" : "EXTERNAL";
  }

  /** クラスを値として呼んだときに動くメンバーの単位。 */
  classUnit(classNode: ts.Node, mode: CallMode): Unit | undefined {
    return mode === "CALL" ? undefined : this.codebase.memberUnit(classNode, mode === "NEW" ? "constructor" : "render");
  }

  /** 同じ記号の宣言の全体から決まる呼び出し先。宣言の指すものが食い違えば AMBIGUOUS。 */
  judge(declarations: readonly ts.Node[], mode: CallMode): Verdict {
    const verdicts = new Set(declarations.map((d) => this.verdictOf(d, mode)));
    if (verdicts.size > 1) return "AMBIGUOUS";
    const [verdict = "EXTERNAL"] = verdicts;
    return verdict;
  }

  /** 式を呼んだときに動く単位が、宣言だけから 1 つに決まれば、その単位。 */
  unitCalledBy(callee: ts.Expression | ts.JsxTagNameExpression, mode: CallMode): Unit | undefined {
    if (ts.isJsxNamespacedName(callee)) return undefined;
    return attempt(() => {
      const declarations = this.codebase.declarationsAt(calledName(unwrap(callee as ts.Expression)));
      return asUnit(this.judge(declarations, mode)) ?? (mode === "JSX" ? asUnit(this.judge(this.lazy.loadedBy(declarations), mode)) : undefined);
    });
  }

  /** 値として書いた名前（`onClick={save}` の `save`）の指す単位。オブジェクトのプロパティなら、その値までたどる。 */
  unitNamedBy(expression: ts.Expression): Unit | undefined {
    const e = unwrap(expression);
    if (!isNameExpression(e)) return undefined;
    return attempt(() => {
      const declarations = this.valueDeclarations(e);
      return asUnit(this.judge(declarations, "CALL")) ?? asUnit(this.judge(this.lazy.loadedBy(declarations), "JSX"));
    });
  }

  /** 名前の指す宣言。オブジェクトのプロパティ（`{ save }`・`{ save: saveOrder }`）なら、その値の宣言までたどる。 */
  valueDeclarations(expression: ts.Identifier | ts.PropertyAccessExpression): ts.Declaration[] {
    let declarations = this.codebase.declarationsAt(lastName(expression));
    for (let depth = 0; depth < PASSING_LIMIT; depth++) {
      const [declaration, another] = declarations;
      if (!declaration || another) break;
      const value = ts.isShorthandPropertyAssignment(declaration) ? declaration.name : ts.isPropertyAssignment(declaration) ? unwrap(declaration.initializer) : undefined;
      if (!value || !isNameExpression(value)) break;
      const next = this.codebase.declarationsAt(lastName(value));
      if (next.length === 0) break;
      declarations = next;
    }
    return declarations;
  }
}

/** 呼び出し先の式のうち、呼ぶものを指す節（`a.b()` の `b`、`a["b"]()` の `"b"`）。 */
export function calledName(callee: ts.Expression): ts.Node {
  if (ts.isPropertyAccessExpression(callee)) return callee.name;
  return ts.isElementAccessExpression(callee) ? callee.argumentExpression : callee;
}

export function asUnit(verdict: Verdict): Unit | undefined {
  return typeof verdict === "object" ? verdict : undefined;
}

/** 型チェッカーが答えられない（例外になる）ものは、決まらないものとして扱う。 */
export function attempt<T>(ask: () => T): T | undefined {
  try {
    return ask();
  } catch {
    return undefined;
  }
}

/** 型だけの宣言や、`abstract`・`declare` のように、ここに実装のない宣言か。 */
function hasNoImplementation(declaration: ts.Node): boolean {
  if (
    ts.isMethodSignatureDeclaration(declaration) ||
    ts.isPropertySignatureDeclaration(declaration) ||
    ts.isCallSignatureDeclaration(declaration) ||
    ts.isConstructSignatureDeclaration(declaration)
  ) {
    return true;
  }
  if ((ts.isFunctionDeclaration(declaration) || ts.isMethodDeclaration(declaration) || ts.isConstructorDeclaration(declaration)) && !declaration.body) return true;
  return hasModifier(declaration, ts.SyntaxKind.AbstractKeyword) || hasModifier(declaration, ts.SyntaxKind.DeclareKeyword);
}
