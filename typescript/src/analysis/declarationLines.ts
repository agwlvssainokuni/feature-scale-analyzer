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
import type { LineCounts } from "../core/amounts.ts";
import { append } from "../core/text.ts";
import type { Codebase, ParsedFile } from "../source/codebase.ts";
import { attributeLines } from "../source/lines.ts";
import { hasModifier, unwrap } from "../source/syntax.ts";
import { attempt } from "./declared.ts";
import type { NameIndex } from "./names.ts";

/** 単位が 1 つもないファイルの、行のまとまり。最上位の宣言（型や定数など）か、文言の辞書の 1 件。 */
export interface DeclarationLines {
  relativePath: string;
  /** 宣言の名前。文言は `<変数>.<鍵>`。 */
  name: string;
  lines: LineCounts;
  /** 使う単位のシグネチャ。使うところがないか、どの機能のものか決まらないところも使っていれば空。 */
  usedBy: ReadonlySet<string>;
}

/** 起動の処理のように、単位にも宣言にも属さない文。どの機能のものかを決められない。 */
const UNDECIDED = Symbol("undecided");

/** 宣言や文言を使うところ：単位のシグネチャ、最上位の宣言、決められないところ。 */
type User = string | ts.Statement | typeof UNDECIDED;

/**
 * 単位が 1 つもないファイルの行を、最上位の宣言と文言ごとに分け、それぞれを使う単位を求める。
 * 呼び出しをたどっても届かない行なので、名前（文言は鍵の文字列）を書いたところで使うとみなす。
 * 取り込みの文のように、どの宣言にも入らない行は含まない。
 */
export function collectDeclarationLines(codebase: Codebase, names: () => NameIndex): DeclarationLines[] {
  const files = codebase.parsed.filter((f) => f.units.length === 0);
  if (files.length === 0) return [];
  const users = new DeclarationUsers(codebase, names());
  const dictionaries = new Map(files.flatMap((f) => [...f.sourceFile.statements]).flatMap((st) => (ts.isVariableStatement(st) ? [[st, textsOf(st)] as const] : [])));
  const keys = new KeyUsers(codebase, users, new Set([...dictionaries.values()].flat().map((t) => t.node)));

  return files.flatMap((file) => {
    const parts: { start: number; end: number; name: string; usedBy: ReadonlySet<string> }[] = [];
    const add = (node: ts.Node, name: string, usedBy: ReadonlySet<string>) => parts.push({ start: node.getStart(), end: node.end, name, usedBy });
    for (const statement of file.sourceFile.statements) {
      const declared = namesDeclaredBy(statement);
      if (!declared) continue;
      const usedBy = users.unitsAmong(users.of(statement));
      const texts = (dictionaries.get(statement as ts.VariableStatement) ?? []).map((text) => ({ ...text, users: keys.of(text.key) }));
      // 1 件でも鍵の文字列で使っていれば辞書とみなし、鍵の見つからない文言は、変数の使い方で決める。
      if (texts.some((t) => t.users.length > 0)) for (const t of texts) add(t.node, t.name, t.users.length > 0 ? users.unitsAmong(t.users) : usedBy);
      else add(statement, declared.join("、"), usedBy);
    }
    const { owned } = attributeLines(file.table, parts);
    return parts.map((part) => ({ relativePath: file.relativePath, name: part.name, lines: owned.get(part)!, usedBy: part.usedBy }));
  });
}

/** 最上位の文が宣言する名前。宣言でない文と、名前で使わない宣言（`declare global` など）は undefined。 */
function namesDeclaredBy(statement: ts.Statement): string[] | undefined {
  if (ts.isVariableStatement(statement)) return statement.declarationList.declarations.flatMap((d) => boundNames(d.name));
  if (ts.isExportAssignment(statement)) return ["default"];
  if (ts.isModuleDeclaration(statement)) return ts.isIdentifier(statement.name) && statement.name.text !== "global" ? [statement.name.text] : undefined;
  if (
    ts.isFunctionDeclaration(statement) ||
    ts.isClassDeclaration(statement) ||
    ts.isInterfaceDeclaration(statement) ||
    ts.isTypeAliasDeclaration(statement) ||
    ts.isEnumDeclaration(statement)
  ) {
    const names = statement.name ? [statement.name.text] : [];
    return hasModifier(statement, ts.SyntaxKind.DefaultKeyword) ? [...names, "default"] : names;
  }
  return undefined;
}

function boundNames(name: ts.BindingName): string[] {
  if (ts.isIdentifier(name)) return [name.text];
  return name.elements.flatMap((e) => (ts.isBindingElement(e) && e.name ? boundNames(e.name) : []));
}

/** 最上位の宣言を、どこが使うか。 */
class DeclarationUsers {
  private readonly codebase: Codebase;
  private readonly names: NameIndex;
  private readonly users = new Map<ts.Statement, Set<User>>();
  private readonly searched = new Set<string>();

  constructor(codebase: Codebase, names: NameIndex) {
    this.codebase = codebase;
    this.names = names;
    // クラスのメンバーの単位は、クラスの宣言も使う。
    for (const { sourceFile, units } of codebase.parsed) {
      for (const st of sourceFile.statements) if (ts.isClassDeclaration(st)) for (const u of units) if (st.getStart() <= u.start && u.end <= st.end) this.add(st, u.signature);
    }
  }

  /** 節を書いたところ。 */
  userAt(node: ts.Node): User {
    const unit = this.codebase.unitAround(node);
    if (unit) return unit.signature;
    const statement = topStatementOf(node);
    return namesDeclaredBy(statement) ? statement : UNDECIDED;
  }

  /** 宣言を使うところ。 */
  of(statement: ts.Statement): Iterable<User> {
    // モジュールの全体を指す名前（`import * as types`）は、中のどの宣言も使いうる。
    const names = this.names.aliasesOf([...(namesDeclaredBy(statement) ?? []), ...this.names.moduleNames]);
    for (const name of names) this.search(name);
    return this.users.get(statement) ?? [];
  }

  /** 使うところから、宣言を通した先まで含めて、使う単位を集める。決められないところが 1 つでもあれば空。 */
  unitsAmong(direct: Iterable<User>): Set<string> {
    const units = new Set<string>();
    const reached = new Set(direct);
    // 集合は回している間に足したものも回るので、宣言を使う宣言もたどれる。
    for (const user of reached) {
      if (user === UNDECIDED) return new Set();
      if (typeof user === "string") units.add(user);
      else for (const next of this.of(user)) reached.add(next);
    }
    return units;
  }

  private add(statement: ts.Statement, user: User): void {
    if (user === statement) return;
    const users = this.users.get(statement);
    if (users) users.add(user);
    else this.users.set(statement, new Set([user]));
  }

  /** name と書いてあるところをすべて調べ、それぞれが使う宣言に結び付ける。 */
  private search(name: string): void {
    if (this.searched.has(name)) return;
    this.searched.add(name);
    const uses = this.names.at(name).map((o) => o.node).filter((node) => !isDeclaredName(node));
    this.codebase.prepareSymbols(uses);
    for (const use of uses) {
      for (const declaration of attempt(() => this.codebase.declarationsAt(use)) ?? []) {
        for (const statement of this.usedStatements(use, declaration)) this.add(statement, this.userAt(use));
      }
    }
  }

  private usedStatements(use: ts.Identifier, declaration: ts.Node): readonly ts.Statement[] {
    if (!this.codebase.fileOf(declaration)) return [];
    if (!ts.isSourceFile(declaration)) return topDeclarationOf(declaration);
    // `types.Order` の `types` が使うのは、右の名前の宣言だけ。モジュールをそのまま渡していれば、すべての宣言を使う。
    const { parent } = use;
    const selects = (ts.isPropertyAccessExpression(parent) && parent.expression === use) || (ts.isQualifiedName(parent) && parent.left === use);
    return selects ? [] : declaration.statements.filter((st) => namesDeclaredBy(st));
  }
}

/** 宣言に付けた名前そのものか（使うところではない）。 */
function isDeclaredName(node: ts.Identifier): boolean {
  const parent = node.parent as ts.Node & { name?: ts.Node };
  return parent.name === node && !ts.isPropertyAccessExpression(parent) && !ts.isShorthandPropertyAssignment(parent);
}

function topStatementOf(node: ts.Node): ts.Statement {
  let n = node;
  while (!ts.isSourceFile(n.parent)) n = n.parent;
  return n as ts.Statement;
}

/** 最上位の名前の宣言なら、その文。関数の中の変数や型のメンバーなど、内側の宣言なら空。 */
function topDeclarationOf(declaration: ts.Node): ts.Statement[] {
  let n = declaration;
  while (ts.isBindingElement(n) || ts.isObjectBindingPattern(n) || ts.isArrayBindingPattern(n)) n = n.parent;
  if (ts.isVariableDeclaration(n)) n = n.parent.parent;
  return n.parent && ts.isSourceFile(n.parent) ? [n as ts.Statement] : [];
}

/** 文言の 1 件。 */
interface Text {
  /** オブジェクトの最上位からの名前を「.」でつないだもの。 */
  key: string;
  /** `<変数>.<鍵>`。 */
  name: string;
  node: ts.PropertyAssignment;
}

/** 変数に入れたオブジェクトの中の文言。 */
function textsOf(statement: ts.VariableStatement): Text[] {
  const collect = (object: ts.ObjectLiteralExpression, variable: string, path: string): Text[] =>
    object.properties.flatMap((property) => {
      if (!ts.isPropertyAssignment(property) || !(ts.isIdentifier(property.name) || ts.isStringLiteral(property.name))) return [];
      const key = path + property.name.text;
      const value = unwrap(property.initializer);
      if (ts.isObjectLiteralExpression(value)) return collect(value, variable, `${key}.`);
      return isText(value) ? [{ key, name: `${variable}.${key}`, node: property }] : [];
    });
  return statement.declarationList.declarations.flatMap(({ name, initializer }) => {
    const value = initializer && unwrap(initializer);
    return value && ts.isIdentifier(name) && ts.isObjectLiteralExpression(value) ? collect(value, name.text, "") : [];
  });
}

function isText(expression: ts.Expression): boolean {
  const e = unwrap(expression);
  if (ts.isBinaryExpression(e)) return e.operatorToken.kind === ts.SyntaxKind.PlusToken && isText(e.left) && isText(e.right);
  return ts.isStringLiteral(e) || ts.isNoSubstitutionTemplateLiteral(e) || ts.isTemplateExpression(e);
}

/**
 * 文言の鍵の文字列を、どこに書いてあるか。
 * ふつうの文字列と紛れないよう、「.」を含むものだけを鍵とみなす。
 */
class KeyUsers {
  private readonly users: DeclarationUsers;
  private readonly exact = new Map<string, User[]>();
  /** 式を埋め込んだテンプレート（`` `status.${s}` ``）の、先頭の決まっている部分。 */
  private readonly prefixes = new Map<string, User[]>();

  constructor(codebase: Codebase, users: DeclarationUsers, texts: ReadonlySet<ts.Node>) {
    this.users = users;
    if (texts.size === 0) return;
    for (const file of codebase.parsed) this.collect(file, texts);
  }

  private collect({ sourceFile }: ParsedFile, texts: ReadonlySet<ts.Node>): void {
    const visit = (node: ts.Node): void => {
      // 文言そのものと、モジュールの名前は、鍵ではない。
      if (texts.has(node) || ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) return;
      if (ts.isStringLiteral(node) || ts.isNoSubstitutionTemplateLiteral(node)) {
        const isPropertyName = ts.isPropertyAssignment(node.parent) && node.parent.name === node;
        if (!isPropertyName && node.text.includes(".")) append(this.exact, node.text, this.users.userAt(node));
      } else if (ts.isTemplateExpression(node) && node.head.text.includes(".")) append(this.prefixes, node.head.text, this.users.userAt(node));
      node.forEachChild(visit);
    };
    sourceFile.forEachChild(visit);
  }

  /** 鍵を使うところ。数で使い分ける文言（`count_one`・`count_other`）は、末尾のない鍵でも使う。 */
  of(key: string): User[] {
    const found = [...(this.exact.get(key) ?? [])];
    const singular = key.replace(/_(zero|one|two|few|many|other)$/, "");
    if (singular !== key) found.push(...(this.exact.get(singular) ?? []));
    for (const [prefix, users] of this.prefixes) if (key.startsWith(prefix)) found.push(...users);
    return found;
  }
}
