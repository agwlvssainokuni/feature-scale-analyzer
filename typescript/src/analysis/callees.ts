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
import { compareText } from "../core/text.ts";
import type { Codebase, Unit } from "../source/codebase.ts";
import { hasModifier, isClass, isFunctionWithBody, unwrap } from "../source/syntax.ts";
import { PassingSet, isInline } from "./callers.ts";
import type { Caller, Callers, InlineFunction, Passing } from "./callers.ts";
import { asUnit, attempt, calledName } from "./declared.ts";
import type { CallMode, DeclaredCallees, Verdict } from "./declared.ts";
import { Inheritance } from "./inheritance.ts";
import { Inflows } from "./inflows.ts";
import { Tracer, mergeTrace } from "./tracer.ts";
import type { Trace } from "./tracer.ts";

/** 呼び出し先を決められなかった理由。並びは、レポートの並びでもある。 */
export const UNRESOLVED_REASONS = [
  "RECEIVER_UNKNOWN",
  "AMBIGUOUS",
  "NO_IMPLEMENTATION",
  "DYNAMIC",
  "RESOLVER_ERROR",
  "NO_VALUE_FLOW",
  "PARTIAL_FLOW",
  "FLOW_LIMIT",
] as const;
export type UnresolvedReason = (typeof UNRESOLVED_REASONS)[number];

/** 1 つの呼び出しで広げる呼び出し先の数の上限。 */
export const CALLEE_LIMIT = 50;

export interface Callee {
  target: Caller;
  /** 流れてきた関数の値を呼ぶときの、値の渡され方。なければ、呼び出し元に到達すればいつも呼ばれるとみなす。 */
  passedBy?: readonly Passing[] | undefined;
}

/** 1 つの呼び出しの呼び出し先。 */
export interface Resolution {
  callees: Callee[];
  /** 外部の呼び出しとして数える数。 */
  external: number;
  unresolved?: UnresolvedReason | undefined;
}

const EXTERNAL: Resolution = { callees: [], external: 1 };

function unresolved(reason: UnresolvedReason): Resolution {
  return { callees: [], external: 0, unresolved: reason };
}

function fromVerdict(verdict: Verdict): Resolution {
  if (verdict === "EXTERNAL") return EXTERNAL;
  return typeof verdict === "string" ? unresolved(verdict) : { callees: [{ target: verdict }], external: 0 };
}

/**
 * 宣言を、呼ばれうる実装へ広げる方法。
 * - flows：その場所へ流れ込む関数の値を集める
 * - implementations：子孫のクラスの実装を集める
 * - itself：その宣言自身も実装になる
 */
interface Expansion {
  declaration: ts.Declaration;
  flows?: true;
  implementations?: true;
  itself?: true;
}

/** 呼び出しの式から、動く関数を決める。 */
export class CalleeResolver {
  private readonly codebase: Codebase;
  private readonly declared: DeclaredCallees;
  private readonly callers: Callers;
  private readonly inheritance: Inheritance;
  private readonly tracer: Tracer;

  constructor(codebase: Codebase, declared: DeclaredCallees, callers: Callers) {
    this.codebase = codebase;
    this.declared = declared;
    this.callers = callers;
    this.inheritance = new Inheritance(codebase);
    this.tracer = new Tracer(codebase, new Inflows(codebase));
  }

  resolve(callee: ts.Expression | ts.JsxTagNameExpression, mode: CallMode): Resolution {
    return attempt(() => this.resolveCallee(callee, mode)) ?? unresolved("RESOLVER_ERROR");
  }

  private resolveCallee(callee: ts.Expression | ts.JsxTagNameExpression, mode: CallMode): Resolution {
    if (ts.isJsxNamespacedName(callee)) return EXTERNAL;
    const e = unwrap(callee as ts.Expression);
    // その場に書いた関数とクラスの中身は、書いた単位のもの。
    if (ts.isFunctionExpression(e) || ts.isArrowFunction(e) || ts.isClassExpression(e)) return EXTERNAL;
    if (ts.isElementAccessExpression(e)) {
      const key = unwrap(e.argumentExpression);
      if (!ts.isStringLiteral(key) && !ts.isNoSubstitutionTemplateLiteral(key) && !ts.isNumericLiteral(key)) return unresolved("DYNAMIC");
    }
    if (this.comesFromMissingModule(e)) return EXTERNAL;

    const declarations = this.codebase.declarationsAt(calledName(e));
    const verdict = declarations.length > 0 ? this.declared.judge(declarations, mode) : undefined;
    const unit = verdict && asUnit(verdict);
    if (mode === "JSX" && !unit) {
      const loaded = this.declared.lazy.loadedBy(declarations);
      if (loaded.length > 0) return fromVerdict(this.declared.judge(loaded, mode));
    }
    const expanded = this.expand(declarations, mode);
    if (expanded) return expanded;
    // 宣言が単位なら、型が any でもその単位（型の宣言のない memo で包んだ部品など）。
    if (verdict === undefined || (!unit && this.codebase.isAny(e))) return unresolved("RECEIVER_UNKNOWN");
    return fromVerdict(verdict);
  }

  /** 見つからないモジュールから取り込んだ名前で始まる式か（`a.b.c()` の `a`）。 */
  private comesFromMissingModule(expression: ts.Expression): boolean {
    let e = expression;
    while (ts.isPropertyAccessExpression(e) || ts.isElementAccessExpression(e) || ts.isCallExpression(e)) e = unwrap(e.expression);
    if (!ts.isIdentifier(e)) return false;
    const symbol = this.codebase.checker.getSymbolAtLocation(e);
    return symbol !== undefined && (symbol.flags & ts.SymbolFlags.Alias) !== 0 && this.codebase.withoutAlias(symbol)!.declarations.length === 0;
  }

  /** 宣言を実装へ広げる方法。広げない宣言は undefined。 */
  private expansionOf(declaration: ts.Declaration, mode: CallMode): Expansion | undefined {
    if (this.codebase.originOf(declaration) === "OUTSIDE") return undefined;
    const { parent } = declaration;
    if (ts.isPropertySignatureDeclaration(declaration) || ts.isMethodSignatureDeclaration(declaration)) {
      if (ts.isInterfaceDeclaration(parent)) return { declaration, flows: true, implementations: true };
      return ts.isTypeLiteralNode(parent) ? { declaration, flows: true } : undefined;
    }
    if (ts.isMethodDeclaration(declaration)) {
      if (ts.isObjectLiteralExpression(parent)) return declaration.body && { declaration, flows: true, itself: true };
      if (!isClass(parent) || hasModifier(declaration, ts.SyntaxKind.StaticKeyword)) return undefined;
      const bodyless = hasModifier(declaration, ts.SyntaxKind.AbstractKeyword) || hasModifier(parent, ts.SyntaxKind.DeclareKeyword);
      // 本体のあるメソッドは、子孫のクラスが上書きしているときだけ広げる。
      const expands = declaration.body ? [...this.inheritance.implementationsOf(declaration)].some((i) => i !== declaration) : bodyless;
      return expands ? { declaration, implementations: true } : undefined;
    }
    if (ts.isPropertyAssignment(declaration) || ts.isShorthandPropertyAssignment(declaration)) return { declaration, flows: true };
    if (!ts.isParameterDeclaration(declaration) && !ts.isBindingElement(declaration) && !ts.isVariableDeclaration(declaration) && !ts.isPropertyDeclaration(declaration)) return undefined;
    if (!declaration.name || !ts.isIdentifier(declaration.name) || asUnit(this.declared.verdictOf(declaration, mode))) return undefined;
    if (ts.isBindingElement(declaration) && !declaration.initializer) {
      // 外部の値から取り出しただけの関数（`const { navigate } = useRouter()`）は、ソースの中を探しても見つからない。
      const { slots, external } = this.tracer.slotsOf(declaration);
      if (external && slots.length <= 1) return undefined;
    }
    return { declaration, flows: true };
  }

  /**
   * 呼び出し先が、関数の値を入れておく場所や、上書きできるメソッドのとき、そこに入りうる実装を集める。
   * 広げる宣言が 1 つもなければ undefined。
   */
  private expand(declarations: readonly ts.Declaration[], mode: CallMode): Resolution | undefined {
    const expansions: Expansion[] = [];
    const trace: Trace = { found: new Map(), external: false, unknown: false, limited: false };
    const units = new Set<Unit>();
    for (const declaration of declarations) {
      const expansion = this.expansionOf(declaration, mode);
      if (expansion) expansions.push(expansion);
      const unit = asUnit(this.declared.verdictOf(declaration, mode));
      if (unit) units.add(unit);
      else if (!expansion) trace[this.codebase.originOf(declaration) === "OUTSIDE" ? "external" : "unknown"] = true;
    }
    if (expansions.length === 0) return undefined;

    const inherited = new Set<ts.Node>();
    for (const { declaration, flows, implementations, itself } of expansions) {
      if (flows) {
        const { slots, external } = this.tracer.slotsOf(declaration);
        mergeTrace(trace, this.tracer.trace(slots));
        if (external || (!implementations && !itself && this.tracer.isFilledByExcluded(declaration, slots))) trace.external = true;
      }
      if (implementations) for (const implementation of this.inheritance.implementationsOf(declaration)) inherited.add(implementation);
      if (itself) mergeTrace(trace, { found: new Map([[declaration, new Set([declaration])]]), external: false, unknown: false, limited: false });
    }

    // 呼び出し先と、値の渡され方。宣言から決まる単位と継承で集めた実装は、値を渡さなくても呼ばれる。
    const reached = new Map<Caller, PassingSet>();
    const passingSetOf = (target: Caller): PassingSet => {
      const set = reached.get(target) ?? new PassingSet();
      reached.set(target, set);
      return set;
    };
    for (const unit of units) passingSetOf(unit).add(undefined);
    let elsewhere = 0;
    for (const candidate of new Set([...trace.found.keys(), ...inherited])) {
      const target = this.callerOf(candidate, mode);
      if (!target) {
        elsewhere += 1;
        continue;
      }
      const set = passingSetOf(target);
      if (inherited.has(candidate)) set.add(undefined);
      for (const place of trace.found.get(candidate) ?? []) set.add(this.callers.passingsOf(place));
    }

    const callees = [...reached].map(([target, set]): Callee => ({ target, passedBy: set.passings })).sort((a, b) => compareText(a.target.signature, b.target.signature));
    if (trace.limited || callees.length > CALLEE_LIMIT) return { callees: callees.filter((c) => units.has(c.target as Unit)).map(({ target }) => ({ target })), external: 0, unresolved: "FLOW_LIMIT" };
    // 外部から来る値もあると分かっていれば、それも 1 件の外部の呼び出しに数える。出どころの分からない値もあれば、未解決のほうに数える。
    const fromOutside = trace.external && !trace.unknown ? 1 : 0;
    const partial = trace.unknown ? "PARTIAL_FLOW" : undefined;
    if (callees.length > 0) return { callees, external: elsewhere + fromOutside, unresolved: partial };
    if (elsewhere > 0) return { callees, external: 1 + fromOutside, unresolved: partial };
    if (fromOutside > 0) return EXTERNAL;
    // 継承だけでたどるもの（インターフェースのメンバーを含む）に実装がなければ、実装がないとする。
    return unresolved(!trace.unknown && expansions.every((x) => x.implementations) ? "NO_IMPLEMENTATION" : "NO_VALUE_FLOW");
  }

  /** 見つかった関数を動かす、グラフの点。除外したファイルのものや、呼ぶ単位のないクラスは undefined。 */
  private callerOf(found: ts.Node, mode: CallMode): Caller | undefined {
    if (this.codebase.originOf(found) !== "SOURCE") return undefined;
    if (isClass(found)) return this.declared.classUnit(found, mode);
    return this.codebase.unitOf(found) ?? this.callers.around(found);
  }

  /** 値として渡す名前が単位か、モジュールの直下のオブジェクトに書いた関数（`CONFIG.run`）を指せば、それ。 */
  named(expression: ts.Expression): Caller | undefined {
    return this.declared.unitNamedBy(expression) ?? attempt(() => this.inlineNamedBy(unwrap(expression)));
  }

  private inlineNamedBy(e: ts.Expression): InlineFunction | undefined {
    if (!ts.isPropertyAccessExpression(e)) return undefined;
    const [declaration, another] = this.declared.valueDeclarations(e);
    if (!declaration || another || !ts.isObjectLiteralExpression(declaration.parent)) return undefined;
    const fn = ts.isPropertyAssignment(declaration) ? unwrap(declaration.initializer) : declaration;
    const target = isFunctionWithBody(fn) ? this.callerOf(fn, "CALL") : undefined;
    return target && isInline(target) ? target : undefined;
  }
}
