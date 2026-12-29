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
import { isFunctionWithBody, isNameExpression, lastName, staticName, unwrap } from "../source/syntax.ts";
import { PASSING_LIMIT } from "./declared.ts";
import type { Inflow, Inflows } from "./inflows.ts";

/** 関数の戻り値をたどる深さの上限。 */
export const RETURN_LIMIT = 3;

/** 受け口に入る値をさかのぼって調べた結果。 */
export interface Trace {
  /** 見つかった関数とクラスから、その値を書いた節へ（同じ関数を、いくつもの場所から渡していることがある）。 */
  found: Map<ts.Node, Set<ts.Node>>;
  /** ソースの外で作られた値があったか（外部の関数の戻り値や、除外したファイルの値）。 */
  external: boolean;
  /** 出どころのわからない値があったか（any の値や、関数でない値など）。 */
  unknown: boolean;
  /** 深さの上限に当たったか。 */
  limited: boolean;
}

/** これまでにたどった深さ。 */
interface Depth {
  passings: number;
  returns: number;
}

/** 値を変えずに返す、よく使う包み（`React.` を付けたものも含む）。最初の引数をそのまま見る。 */
const TRANSPARENT = new Set(["useCallback", "memo", "forwardRef"]);

function emptyTrace(): Trace {
  return { found: new Map(), external: false, unknown: false, limited: false };
}

export function mergeTrace(target: Trace, source: Trace): void {
  for (const [found, places] of source.found) for (const place of places) addFound(target, found, place);
  target.external ||= source.external;
  target.unknown ||= source.unknown;
  target.limited ||= source.limited;
}

function addFound(trace: Trace, found: ts.Node, place: ts.Node): void {
  const places = trace.found.get(found);
  if (places) places.add(place);
  else trace.found.set(found, new Set([place]));
}

/** 受け口から流れ込む値をさかのぼり、そこに入りうる関数を集める。 */
export class Tracer {
  private readonly codebase: Codebase;
  private readonly inflows: Inflows;
  private readonly known = new Map<ts.Node, Trace>();

  constructor(codebase: Codebase, inflows: Inflows) {
    this.codebase = codebase;
    this.inflows = inflows;
  }

  /**
   * 宣言の値が入る受け口。オブジェクトの分割代入の要素は、分割する値の型の同じ名前のメンバーからも値が入る。
   * external は、ソースの外の宣言（外部の依存の型のメンバーなど）からも値が入ること。
   */
  slotsOf(declaration: ts.Node): { slots: ts.Node[]; external: boolean } {
    const sources = new Set([declaration]);
    let members: ts.Node[] | undefined;
    if (ts.isBindingElement(declaration) && ts.isObjectBindingPattern(declaration.parent)) {
      const name = staticName(declaration.propertyName ?? declaration.name);
      if (name !== undefined) members = this.inflows.membersOf(this.codebase.checker.getTypeAtLocation(declaration.parent), name);
      for (const member of members ?? []) sources.add(member);
    }
    const slots = [...sources].filter((s) => this.codebase.originOf(s) !== "OUTSIDE");
    let external = slots.length < sources.size;
    if (members?.length === 0 && !external && !this.hasInflow(slots)) {
      // `const { t } = useTranslation()` のように、型にメンバーの宣言がなくても、外部の値から取り出したものなら外部とする。
      const source = destructuredValue(declaration as ts.BindingElement);
      external = source !== undefined && this.isExternalValue(source);
    }
    return { slots, external };
  }

  private hasInflow(slots: readonly ts.Node[]): boolean {
    return slots.some((slot) => this.inflows.into(slot).length > 0);
  }

  /** 除外したファイルの宣言で、流れ込む値が見つからないか。値はそのファイルの中で決まるので、外部のものとみなす。 */
  isFilledByExcluded(declaration: ts.Node, slots: readonly ts.Node[]): boolean {
    return this.codebase.originOf(declaration) === "EXCLUDED" && !this.hasInflow(slots);
  }

  trace(slots: readonly ts.Node[]): Trace {
    const merged = emptyTrace();
    for (const slot of slots) mergeTrace(merged, this.traceSlot(slot));
    return merged;
  }

  private traceSlot(start: ts.Node): Trace {
    const known = this.known.get(start);
    if (known) return known;
    const run = new TraceRun(this, this.codebase);
    run.enter(start, { passings: 0, returns: 0 });
    // 集合と違って並びには重なりがないので、回している間に足した受け口も順にたどれる。
    for (const { slot, depth } of run.queue) {
      for (const inflow of this.inflows.into(slot)) run.follow(inflow, depth);
    }
    // 上限に当たった結果も、いつもこの受け口から深さ 0 でたどったものなので、使い回せる。
    this.known.set(start, run.trace);
    return run.trace;
  }

  membersOf(value: ts.Expression, name: string): ts.Declaration[] {
    return this.codebase.isAny(value) ? [] : this.inflows.membersOf(this.codebase.checker.getTypeAtLocation(value), name);
  }

  /** 名前の指すものの宣言がすべて、ソースの外か除外したファイルにあるか。any の値は、外部かどうかも決まらない。 */
  isDeclaredElsewhere(name: ts.Expression): boolean {
    if (!isNameExpression(name) || this.codebase.isAny(name)) return false;
    const declarations = this.codebase.declarationsAt(lastName(name));
    return declarations.length > 0 && declarations.every((d) => this.codebase.originOf(d) !== "SOURCE");
  }

  /** ソースの外で作られた値か（外部の関数の戻り値か、外部の値とそのプロパティ）。 */
  isExternalValue(expression: ts.Expression): boolean {
    const e = unwrap(expression);
    if (!ts.isCallExpression(e)) return this.isDeclaredElsewhere(e);
    const callee = unwrap(e.expression);
    return !isTransparent(callee) && !this.functionCalledBy(callee) && this.isDeclaredElsewhere(callee);
  }

  /** 呼び出し先の名前の指す、計測するファイルの関数。戻り値の受け口になる。 */
  functionCalledBy(callee: ts.Expression): ts.Node | undefined {
    if (!isNameExpression(callee)) return undefined;
    for (const declaration of this.codebase.declarationsAt(lastName(callee))) {
      if (this.codebase.originOf(declaration) !== "SOURCE") continue;
      if ((ts.isFunctionDeclaration(declaration) || ts.isMethodDeclaration(declaration)) && declaration.body) return declaration;
      if (!ts.isVariableDeclaration(declaration) || !declaration.initializer) continue;
      let value = unwrap(declaration.initializer);
      while (ts.isCallExpression(value) && isTransparent(unwrap(value.expression)) && value.arguments[0]) value = unwrap(value.arguments[0]);
      if (ts.isArrowFunction(value) || ts.isFunctionExpression(value)) return value;
    }
    return undefined;
  }
}

/** 1 つの受け口から始める、幅優先のたどり。 */
class TraceRun {
  readonly trace = emptyTrace();
  readonly queue: { slot: ts.Node; depth: Depth }[] = [];
  private readonly visited = new Map<ts.Node, Depth[]>();
  private readonly tracer: Tracer;
  private readonly codebase: Codebase;

  constructor(tracer: Tracer, codebase: Codebase) {
    this.tracer = tracer;
    this.codebase = codebase;
  }

  /** 受け口に入る。上限を超えていれば印を付けて止まり、同じか浅い深さで見たことがあれば何もしない。 */
  enter(slot: ts.Node, depth: Depth): void {
    if (depth.passings > PASSING_LIMIT || depth.returns > RETURN_LIMIT) {
      this.trace.limited = true;
      return;
    }
    const seen = this.visited.get(slot) ?? [];
    if (seen.some((d) => d.passings <= depth.passings && d.returns <= depth.returns)) return;
    this.visited.set(slot, [...seen, depth]);
    this.queue.push({ slot, depth });
  }

  follow(inflow: Inflow, depth: Depth): void {
    try {
      this.followInflow(inflow, depth);
    } catch {
      // 型チェッカーが答えられない値は、出どころのわからないものとする。
      this.trace.unknown = true;
    }
  }

  private followInflow(inflow: Inflow, depth: Depth): void {
    const { kind, node } = inflow;
    if (kind === "ELEMENT") {
      // どの要素かは決められないので、外部の値かどうかだけを見る。
      if (this.tracer.isExternalValue(node)) this.trace.external = true;
    } else if (kind === "MEMBER") {
      this.followDeclarations(this.tracer.membersOf(node, inflow.name), node, depth);
    } else if (ts.isShorthandPropertyAssignment(node)) {
      this.followDeclarations(this.codebase.declarationsAt(node.name), node, depth);
    } else if (ts.isMethodDeclaration(node)) {
      this.followDeclarations([node], node, depth);
    } else {
      this.followExpression(node as ts.Expression, node, depth);
    }
  }

  /** 式の値をさかのぼる。place は、受け口に渡した値を書いた節。 */
  private followExpression(expression: ts.Expression, place: ts.Node, depth: Depth): void {
    const e = unwrap(expression);
    if (ts.isArrowFunction(e) || ts.isFunctionExpression(e) || ts.isClassExpression(e)) addFound(this.trace, e, place);
    else if (isNameExpression(e)) this.followDeclarations(this.codebase.isAny(e) ? [] : this.codebase.declarationsAt(lastName(e)), place, depth);
    else if (ts.isCallExpression(e)) this.followCall(e, place, depth);
    else if (ts.isConditionalExpression(e)) {
      this.followExpression(e.whenTrue, place, depth);
      this.followExpression(e.whenFalse, place, depth);
    } else if (ts.isBinaryExpression(e) && isChoice(e.operatorToken.kind)) {
      this.followExpression(e.left, place, depth);
      this.followExpression(e.right, place, depth);
    } else this.trace.unknown = true;
  }

  private followCall(call: ts.CallExpression, place: ts.Node, depth: Depth): void {
    const callee = unwrap(call.expression);
    if (isTransparent(callee)) {
      const [first] = call.arguments;
      if (first) this.followExpression(first, place, depth);
      else this.trace.unknown = true;
      return;
    }
    const fn = this.tracer.functionCalledBy(callee);
    if (fn) this.enter(fn, { ...depth, returns: depth.returns + 1 });
    else if (this.tracer.isDeclaredElsewhere(callee)) this.trace.external = true;
    else this.trace.unknown = true;
  }

  private followDeclarations(declarations: readonly ts.Node[], place: ts.Node, depth: Depth): void {
    if (declarations.length === 0) this.trace.unknown = true;
    const implemented = declarations.some(isFunctionWithBody);
    for (const declaration of declarations) {
      const origin = this.codebase.originOf(declaration);
      // 単位の変数（`const save = () => {}`）は、関数宣言と同じく、名前を書いたところが渡したものとする。
      if (isFunctionWithBody(declaration) || ts.isClassDeclaration(declaration) || this.codebase.unitOf(declaration)) {
        if (origin === "OUTSIDE") this.trace.external = true;
        else addFound(this.trace, declaration, place);
      } else if (isSlot(declaration)) {
        const { slots, external } = this.tracer.slotsOf(declaration);
        if (external || this.tracer.isFilledByExcluded(declaration, slots)) this.trace.external = true;
        for (const slot of slots) this.enter(slot, { ...depth, passings: depth.passings + 1 });
      } else if (!(implemented && (ts.isFunctionDeclaration(declaration) || ts.isMethodDeclaration(declaration)))) {
        // オーバーロードのシグネチャは、並んで書いてある実装のほうで見る。
        if (origin === "SOURCE") this.trace.unknown = true;
        else this.trace.external = true;
      }
    }
  }
}

/** 値を入れておく宣言か。 */
function isSlot(node: ts.Node): boolean {
  return (
    ts.isParameterDeclaration(node) ||
    ts.isBindingElement(node) ||
    ts.isVariableDeclaration(node) ||
    ts.isPropertyDeclaration(node) ||
    ts.isPropertySignatureDeclaration(node) ||
    ts.isMethodSignatureDeclaration(node) ||
    ts.isPropertyAssignment(node) ||
    ts.isShorthandPropertyAssignment(node)
  );
}

/** どちらかの側の値になる演算子か。 */
function isChoice(operator: ts.SyntaxKind): boolean {
  return operator === ts.SyntaxKind.QuestionQuestionToken || operator === ts.SyntaxKind.BarBarToken || operator === ts.SyntaxKind.AmpersandAmpersandToken;
}

function isTransparent(callee: ts.Expression): boolean {
  if (ts.isIdentifier(callee)) return TRANSPARENT.has(callee.text);
  return ts.isPropertyAccessExpression(callee) && ts.isIdentifier(callee.expression) && callee.expression.text === "React" && TRANSPARENT.has(callee.name.text);
}

/** 分割代入の要素の、もとの値（変数の宣言で分割しているもの）。 */
function destructuredValue(element: ts.BindingElement): ts.Expression | undefined {
  let owner: ts.Node = element;
  while (ts.isBindingElement(owner)) owner = owner.parent.parent;
  return ts.isVariableDeclaration(owner) ? owner.initializer : undefined;
}
