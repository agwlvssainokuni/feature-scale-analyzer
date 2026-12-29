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
import { isFunctionWithBody } from "../source/syntax.ts";
import { attempt } from "./declared.ts";
import type { DeclaredCallees } from "./declared.ts";
import { NameIndex } from "./names.ts";

/**
 * 単位でない関数。モジュールの直下のオブジェクトなどに書いた関数で、行は単位の外に数える。
 * 中の呼び出しをたどれるように、呼ばれるものだけを呼び出しのグラフに入れる。
 */
export interface InlineFunction {
  /** `<相対パス>#(単位でない関数 <行>:<列>)`。 */
  signature: string;
  node: ts.Node;
}

/** 呼び出しのグラフの点。 */
export type Caller = Unit | InlineFunction;

export function isInline(caller: Caller): caller is InlineFunction {
  return "node" in caller;
}

/** 関数の値の、渡され方の 1 つ。 */
export interface Passing {
  /** 値を渡した側のシグネチャ。 */
  by: string;
  /** 値を引数か JSX の属性で直接受け取った単位のシグネチャ。直接渡していなければなし。 */
  to?: string;
}

/** モジュールの直下で、値に名前を付けて残す宣言。 */
type ModuleValue = ts.VariableDeclaration | ts.ExportAssignment;

/** 節を、どの関数が動かすのかを決める。 */
export class Callers {
  private readonly codebase: Codebase;
  private readonly declared: DeclaredCallees;
  private readonly inline = new Map<ts.Node, InlineFunction>();
  private readonly passings = new Map<ts.Node, readonly Passing[] | undefined>();
  private readonly references = new Map<ModuleValue, ts.Identifier[]>();
  private nameIndex: NameIndex | undefined;

  constructor(codebase: Codebase, declared: DeclaredCallees) {
    this.codebase = codebase;
    this.declared = declared;
  }

  /** 名前の索引（使うときに作る）。 */
  get names(): NameIndex {
    return (this.nameIndex ??= new NameIndex(this.codebase));
  }

  /** 節を動かす単位か、単位でない関数。モジュールを読み込むときに動く節なら undefined。 */
  around(node: ts.Node): Caller | undefined {
    return this.codebase.unitAround(node) ?? this.inlineAround(node);
  }

  /** 節を含むいちばん外側の関数。中に書いた関数の呼び出しも、単位と同じくこの関数のものとする。 */
  private inlineAround(node: ts.Node): InlineFunction | undefined {
    const file = this.codebase.fileOf(node);
    let outermost: ts.Node | undefined;
    for (let n: ts.Node | undefined = node; n; n = n.parent) if (isFunctionWithBody(n)) outermost = n;
    if (!file || !outermost) return undefined;
    let inline = this.inline.get(outermost);
    if (!inline) {
      const { line, column } = file.table.placeAt(outermost.getStart());
      inline = { signature: `${file.relativePath}#(単位でない関数 ${line}:${column})`, node: outermost };
      this.inline.set(outermost, inline);
    }
    return inline;
  }

  /** 値を書いた節から、その値の渡され方。渡した側が決まらなければ undefined。 */
  passingsOf(place: ts.Node): readonly Passing[] | undefined {
    if (!this.passings.has(place)) this.passings.set(place, this.findPassings(place, new Set()));
    return this.passings.get(place);
  }

  /**
   * 関数の中に書いた値は、その関数が渡す。モジュールの直下の値（設定のオブジェクトなど）の中に書いたものは、
   * その値を使うところが渡す。別のモジュールの直下の値から使っていれば、さらにそれを使うところまでさかのぼる。
   */
  private findPassings(place: ts.Node, visited: Set<ModuleValue>): readonly Passing[] | undefined {
    // 値が関数のとき、その関数自身を渡した側としないように、単位の外では囲む側から探す。
    const by = this.codebase.unitAround(place) ?? this.inlineAround(place.parent);
    if (by) {
      const to = this.receiverOf(place);
      return [to ? { by: by.signature, to: to.signature } : { by: by.signature }];
    }
    const value = moduleValueAround(place);
    if (!value) return undefined;
    if (visited.has(value)) return [];
    visited.add(value);
    const found = this.referencesTo(value).map((reference) => this.findPassings(reference, visited));
    // 使うところが見つからないか、1 つでも決まらなければ、全体が決まらない。
    if (found.length === 0 || found.includes(undefined)) return undefined;
    return found.flatMap((passings) => passings!);
  }

  /** 値を直接受け取る単位。引数や属性のオブジェクトの中に書いた値と、値のプロパティ（`config.list`）を渡すことも含む。 */
  private receiverOf(place: ts.Node): Unit | undefined {
    let value = place;
    let { parent } = value;
    while (
      ts.isParenthesizedExpression(parent) ||
      ts.isObjectLiteralElementLike(parent) ||
      ts.isObjectLiteralExpression(parent) ||
      ts.isJsxExpression(parent) ||
      (ts.isPropertyAccessExpression(parent) && parent.expression === value)
    ) {
      value = parent;
      parent = value.parent;
    }
    if (ts.isCallExpression(parent) || ts.isNewExpression(parent)) return parent.expression === value ? undefined : this.declared.unitNamedBy(parent.expression);
    if (!ts.isJsxAttribute(parent) && !ts.isJsxSpreadAttribute(parent)) return undefined;
    const { tagName } = parent.parent.parent as ts.JsxOpeningElement | ts.JsxSelfClosingElement;
    return ts.isJsxNamespacedName(tagName) ? undefined : this.declared.unitNamedBy(tagName as ts.Expression);
  }

  /** モジュールの直下の値を使うところ。 */
  private referencesTo(value: ModuleValue): readonly ts.Identifier[] {
    let references = this.references.get(value);
    if (!references) {
      const name = ts.isExportAssignment(value) ? "default" : (value.name as ts.Identifier).text;
      references = [...this.names.aliasesOf([name])]
        .flatMap((alias) => this.names.at(alias))
        .filter(({ node, inType }) => !inType && node !== (value as ts.VariableDeclaration).name)
        .map(({ node }) => node)
        .filter((node) => attempt(() => this.codebase.declarationsAt(node))?.includes(value));
      this.references.set(value, references);
    }
    return references;
  }
}

/** 節を含む、モジュールの直下の値の宣言。直下に書いた呼び出しの文など、値を残さないものは undefined。 */
function moduleValueAround(node: ts.Node): ModuleValue | undefined {
  for (let n = node; n && !ts.isSourceFile(n); n = n.parent) {
    if (ts.isExportAssignment(n)) return n;
    if (ts.isVariableDeclaration(n) && ts.isVariableStatement(n.parent.parent) && ts.isSourceFile(n.parent.parent.parent)) return ts.isIdentifier(n.name) ? n : undefined;
  }
  return undefined;
}

/** 渡され方を集め、重なりを除いて決まった順に並べる。 */
export class PassingSet {
  private readonly byKey = new Map<string, Passing>();
  private unconditional = false;

  add(passings: readonly Passing[] | undefined): void {
    if (!passings) this.unconditional = true;
    else for (const passing of passings) this.byKey.set(`${passing.by}\n${passing.to ?? ""}`, passing);
  }

  /** 渡した側の決まらない道が 1 つでもあれば undefined（どこからでも呼ばれるとみなす）。 */
  get passings(): readonly Passing[] | undefined {
    if (this.unconditional) return undefined;
    return [...this.byKey].sort(([a], [b]) => compareText(a, b)).map(([, passing]) => passing);
  }
}
