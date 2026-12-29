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
import { compareText, visible } from "../core/text.ts";
import type { Codebase, ParsedFile } from "../source/codebase.ts";
import { attributeExpression, isComponentTag, isDynamicImport, oneLineText } from "../source/syntax.ts";
import { CalleeResolver } from "./callees.ts";
import type { Resolution, UnresolvedReason } from "./callees.ts";
import { Callers, isInline } from "./callers.ts";
import type { InlineFunction, Passing } from "./callers.ts";
import type { DeclaredCallees } from "./declared.ts";

/** ソースの 1 か所の呼び出しから、1 つの呼び出し先への辺。 */
export interface CallEdge {
  /** 呼び出し元のシグネチャ。 */
  caller: string;
  /** 呼び出し先のシグネチャ。 */
  callee: string;
  /** 流れてきた関数の値を呼ぶ辺の、値の渡され方。なければ条件のない辺。 */
  passedBy?: readonly Passing[] | undefined;
}

/** 呼び出し先を決められなかった呼び出し。 */
export interface UnresolvedCall {
  reason: UnresolvedReason;
  path: string;
  line: number;
  column: number;
  caller: string;
  /** 呼び出しの式を 1 行にして、見せられる形にしたもの。 */
  expression: string;
}

export interface CallGraph {
  edges: CallEdge[];
  /** 単位でない関数のシグネチャ。到達の途中の点で、到達した単位には数えない。 */
  inlineFunctions: ReadonlySet<string>;
  /** 相対パス・行・列・式・理由・呼び出し元の順。 */
  unresolved: UnresolvedCall[];
  /** 外部の呼び出し（ソースの外の関数や、単位でないものの呼び出し）の数。 */
  externalCalls: number;
}

/**
 * 呼び出しのグラフを作る。単位の中の呼び出し・`new`・部品の要素と、引数と属性の値に書いた関数の名前を辺にする。
 * routeElements は、ルートの定義の element に書いた要素。画面を開いたときに動くもので、書いた単位が呼ぶのではないので数えない。
 */
export function buildCallGraph(codebase: Codebase, declared: DeclaredCallees, callers: Callers, routeElements: ReadonlySet<ts.Node>): CallGraph {
  return new CallCollector(new CalleeResolver(codebase, declared, callers), routeElements).collect(codebase);
}

class CallCollector {
  private readonly resolver: CalleeResolver;
  private readonly routeElements: ReadonlySet<ts.Node>;
  private readonly edges: CallEdge[] = [];
  private readonly unresolved: UnresolvedCall[] = [];
  private readonly inlineFunctions = new Set<InlineFunction>();
  private externalCalls = 0;

  constructor(resolver: CalleeResolver, routeElements: ReadonlySet<ts.Node>) {
    this.resolver = resolver;
    this.routeElements = routeElements;
  }

  collect(codebase: Codebase): CallGraph {
    for (const file of codebase.parsed) {
      if (file.units.length > 0) file.sourceFile.forEachChild((node) => this.visit(node, file, (at) => codebase.unitAround(at)?.signature));
    }
    // 単位でない関数は、呼ばれると分かったものだけをたどる。回している間に見つかったものも、続けてたどる。
    for (const { node, signature } of this.inlineFunctions) {
      const file = codebase.fileOf(node)!;
      node.forEachChild((child) => this.visit(child, file, () => signature));
    }
    this.unresolved.sort(
      (a, b) =>
        compareText(a.path, b.path) || a.line - b.line || a.column - b.column || compareText(a.expression, b.expression) || compareText(a.reason, b.reason) || compareText(a.caller, b.caller),
    );
    return { edges: this.edges, inlineFunctions: new Set([...this.inlineFunctions].map((f) => f.signature)), unresolved: this.unresolved, externalCalls: this.externalCalls };
  }

  private visit(node: ts.Node, file: ParsedFile, callerOf: (node: ts.Node) => string | undefined): void {
    if (this.routeElements.has(node)) return;
    if (ts.isCallExpression(node) || ts.isNewExpression(node)) {
      const caller = isDynamicImport(node) ? undefined : callerOf(node);
      if (caller !== undefined) {
        this.record(this.resolver.resolve(node.expression, ts.isNewExpression(node) ? "NEW" : "CALL"), caller, file, node, node);
        for (const argument of node.arguments ?? []) this.recordNamed(argument, caller);
      }
    } else if (isComponentTag(node)) {
      const caller = callerOf(node);
      if (caller !== undefined) this.record(this.resolver.resolve(node.tagName, "JSX"), caller, file, node, node.tagName);
    } else if (ts.isJsxAttribute(node)) {
      const value = attributeExpression(node);
      const caller = value && callerOf(node);
      if (caller !== undefined) this.recordNamed(value!, caller);
    }
    node.forEachChild((child) => this.visit(child, file, callerOf));
  }

  /** 呼び出し 1 つ分を加える。shown は、未解決のときに見せる式。 */
  private record({ callees, external, unresolved }: Resolution, caller: string, file: ParsedFile, call: ts.Node, shown: ts.Node): void {
    for (const { target, passedBy } of callees) {
      if (isInline(target)) this.inlineFunctions.add(target);
      this.edges.push({ caller, callee: target.signature, passedBy });
    }
    this.externalCalls += external;
    if (unresolved) this.unresolved.push({ reason: unresolved, path: file.relativePath, ...file.table.placeAt(call.getStart()), caller, expression: visible(oneLineText(shown)) });
  }

  /** 値として渡した関数の名前。渡した先で呼ばれるので、呼び出しと同じく辺にする。 */
  private recordNamed(value: ts.Expression, caller: string): void {
    const target = this.resolver.named(value);
    if (!target) return;
    if (isInline(target)) this.inlineFunctions.add(target);
    this.edges.push({ caller, callee: target.signature });
  }
}
