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

/** ソースに書いた名前の 1 つ。 */
export interface Occurrence {
  node: ts.Identifier;
  /** 型の中に書いてあるか。 */
  inType: boolean;
}

/**
 * どの名前を、どこに書いてあるかの索引。取り込みとエクスポートの文に書いた名前は、使うところに数えない。
 * 名前の指すものを型チェッカーに尋ねるのは遅いので、まず名前の合うものだけに絞るために使う。
 */
export class NameIndex {
  private readonly occurrences = new Map<string, Occurrence[]>();
  /** 取り込みとエクスポートで付け替えた名前（もとの名前 → 新しい名前）。既定のエクスポートの名前は `default`。 */
  private readonly renames = new Map<string, string[]>();
  /** `import * as types` の `types` のような、モジュールの全体を指す名前。 */
  readonly moduleNames = new Set<string>();

  constructor(codebase: Codebase) {
    for (const { sourceFile } of codebase.parsed) sourceFile.forEachChild((node) => this.collect(node, false));
  }

  /** 名前と、それを付け替えた名前（付け替えを重ねたものを含む）。 */
  aliasesOf(names: Iterable<string>): Set<string> {
    const all = new Set(names);
    // 集合は回している間に足したものも回るので、付け替えた名前の付け替えもたどれる。
    for (const name of all) for (const renamed of this.renames.get(name) ?? []) all.add(renamed);
    return all;
  }

  at(name: string): readonly Occurrence[] {
    return this.occurrences.get(name) ?? [];
  }

  private collect(node: ts.Node, inType: boolean): void {
    if (ts.isIdentifier(node)) append(this.occurrences, node.text, { node, inType });
    else if (ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) this.collectRenames(node);
    else if (ts.isExportAssignment(node) && ts.isIdentifier(node.expression)) append(this.renames, node.expression.text, "default");
    else {
      const inside = inType || ts.isTypeNode(node) || ts.isInterfaceDeclaration(node) || ts.isTypeAliasDeclaration(node);
      node.forEachChild((child) => this.collect(child, inside));
    }
  }

  private collectRenames(node: ts.Node): void {
    if (ts.isImportClause(node) && node.name) append(this.renames, "default", node.name.text);
    else if ((ts.isImportSpecifier(node) || ts.isExportSpecifier(node)) && node.propertyName) append(this.renames, node.propertyName.text, node.name.text);
    else if ((ts.isNamespaceImport(node) || ts.isNamespaceExport(node)) && ts.isIdentifier(node.name)) this.moduleNames.add(node.name.text);
    node.forEachChild((child) => this.collectRenames(child));
  }
}
