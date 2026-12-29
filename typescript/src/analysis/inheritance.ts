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
import { declarationsOf } from "../source/codebase.ts";
import type { Codebase } from "../source/codebase.ts";
import { hasModifier, isClass, staticName, unwrap } from "../source/syntax.ts";
import type { ClassNode } from "../source/syntax.ts";
import { attempt } from "./declared.ts";

/** クラスとインターフェースの継承の索引。計測するファイルのクラスを子孫として集める。 */
export class Inheritance {
  private readonly codebase: Codebase;
  /** クラスかインターフェースの宣言 → それを継承・実装するクラス（間に別の型をはさむものを含む）。 */
  private readonly descendants = new Map<ts.Node, ClassNode[]>();

  constructor(codebase: Codebase) {
    this.codebase = codebase;
    const visit = (node: ts.Node): void => {
      if (isClass(node)) for (const ancestor of this.ancestorsOf(node)) append(this.descendants, ancestor, node);
      node.forEachChild(visit);
    };
    for (const { sourceFile } of codebase.parsed) sourceFile.forEachChild(visit);
  }

  private ancestorsOf(node: ClassNode): Set<ts.Node> {
    const ancestors = new Set<ts.Node>();
    const climb = (from: ClassNode | ts.InterfaceDeclaration): void => {
      for (const type of (from.heritageClauses ?? []).flatMap((clause) => [...clause.types])) {
        const name = ts.isTypeReferenceNode(type) ? type.typeName : type.expression;
        for (const declaration of attempt(() => this.codebase.declarationsAt(name)) ?? []) {
          // 外部の依存の型（React.Component など）から先はたどらない。
          if (!(isClass(declaration) || ts.isInterfaceDeclaration(declaration)) || this.codebase.originOf(declaration) === "OUTSIDE") continue;
          if (ancestors.has(declaration)) continue;
          ancestors.add(declaration);
          climb(declaration);
        }
      }
    };
    climb(node);
    return ancestors;
  }

  /**
   * メンバーの宣言の、子孫のクラスでの実装。子孫が自分で書いたものと、途中のクラスから受け継いだもの。
   * 関数を入れたプロパティも実装とみなす。
   */
  implementationsOf(member: ts.Declaration): Set<ts.Node> {
    const implementations = new Set<ts.Node>();
    const name = staticName((member as ts.Declaration & { name?: ts.Node }).name);
    if (name === undefined || !member.parent) return implementations;
    for (const descendant of this.descendants.get(member.parent) ?? []) {
      for (const declaration of declarationsOf(this.instanceType(descendant)?.getProperty(name))) {
        if (hasModifier(declaration, ts.SyntaxKind.StaticKeyword)) continue;
        if (ts.isMethodDeclaration(declaration) && declaration.body) implementations.add(declaration);
        else if (ts.isPropertyDeclaration(declaration) && declaration.initializer) {
          const value = unwrap(declaration.initializer);
          if (ts.isArrowFunction(value) || ts.isFunctionExpression(value)) implementations.add(value);
        }
      }
    }
    return implementations;
  }

  private instanceType(node: ClassNode): ts.Type | undefined {
    const { checker } = this.codebase;
    const symbol = node.name && checker.getSymbolAtLocation(node.name);
    return symbol ? checker.getDeclaredTypeOfSymbol(symbol) : checker.getTypeAtLocation(node).getConstructSignatures()[0]?.getReturnType();
  }
}
