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
import fs from "node:fs";
import path from "node:path";
import type { Compiler } from "../compiler/compiler.ts";
import * as ts from "../compiler/ts.ts";
import { noLines } from "../core/amounts.ts";
import type { LineCounts } from "../core/amounts.ts";
import { InternalError, errorName } from "../core/problems.ts";
import { compareText } from "../core/text.ts";
import type { ProjectScan } from "../project/scan.ts";
import { LineTable, attributeLines, decode, isComplete } from "./lines.ts";
import type { Span } from "./lines.ts";
import { findUnits } from "./units.ts";
import type { FoundUnit } from "./units.ts";

/** 到達と按分の単位と、その行。 */
export interface MeasuredUnit {
  /** `<相対パス>#<名前>`。 */
  signature: string;
  name: string;
  lines: LineCounts;
}

/** 構文木の中の場所の分かる単位。 */
export interface Unit extends MeasuredUnit, Span {
  relativePath: string;
}

/** 計測したファイル。単位の行・単位の外・未帰属の合計が、ファイルの行になる。 */
export interface MeasuredFile {
  relativePath: string;
  totals: LineCounts;
  /** シグネチャの順。 */
  units: readonly MeasuredUnit[];
  outside: LineCounts;
  unattributed: LineCounts;
  /** 解析できなかった理由。このときはすべての行を outside に数え、単位は持たない。 */
  failure: string | undefined;
}

/** 解析できたファイル。 */
export interface ParsedFile extends MeasuredFile {
  units: readonly Unit[];
  sourceFile: ts.SourceFile;
  table: LineTable;
}

/** 宣言のある場所。SOURCE は計測するファイル、EXCLUDED は除外したファイル、OUTSIDE は外部の依存や型の宣言のファイル。 */
export type Origin = "SOURCE" | "EXCLUDED" | "OUTSIDE";

/**
 * 計測するコードの全体。ファイルごとの計測の結果と、構文木の節から単位や宣言を引く手段を持つ。
 * 節はどれも 1 つのプログラムのものなので、同じ宣言はいつも同じ節になり、そのまま鍵に使える。
 */
export class Codebase {
  /** 計測するファイルのすべて（相対パスの順）。 */
  readonly files: readonly MeasuredFile[];
  /** そのうち、解析できたもの。 */
  readonly parsed: readonly ParsedFile[];
  readonly checker: ts.Checker;
  private readonly unitsByDeclaration = new Map<ts.Node, Unit>();
  private readonly membersByClass = new Map<ts.Node, Map<string, Unit>>();
  private readonly parsedBySourceFile = new Map<ts.SourceFile, ParsedFile>();
  private readonly origins = new Map<ts.SourceFile, { origin: Origin; relativePath: string }>();
  private readonly pathsByOrigin: Readonly<Record<"SOURCE" | "EXCLUDED", ReadonlyMap<string, string>>>;
  private readonly symbols = new Map<ts.Node, ts.Symbol | undefined>();

  constructor(compiler: Compiler, scan: ProjectScan) {
    const pathsOf = (files: ProjectScan["targets"]) => new Map(files.map((f) => [compilerPath(f.absolutePath), f.relativePath]));
    this.pathsByOrigin = { SOURCE: pathsOf(scan.targets), EXCLUDED: pathsOf(scan.excluded) };

    const texts = new Map<string, string>();
    const unreadable = new Map<string, string>();
    for (const { absolutePath } of scan.targets) {
      const file = compilerPath(absolutePath);
      try {
        texts.set(file, decode(fs.readFileSync(absolutePath)));
      } catch (e) {
        unreadable.set(file, `ファイルを読めません（${errorName(e)}）`);
      }
    }
    const { program, checker } = compiler.open(scan.programFiles, scan.options, texts);
    this.checker = checker;
    this.files = [...this.pathsByOrigin.SOURCE].map(([file, relativePath]) => {
      const failure = unreadable.get(file);
      if (failure !== undefined) return { relativePath, totals: noLines(), units: [], outside: noLines(), unattributed: noLines(), failure };
      const sourceFile = program.getSourceFile(file);
      if (!sourceFile) throw new InternalError(`コンパイラのプログラムにファイルがありません：${relativePath}`);
      return this.measure(relativePath, sourceFile, program.getSyntacticDiagnostics(file)[0]?.text);
    });
    this.parsed = [...this.parsedBySourceFile.values()];
  }

  private measure(relativePath: string, sourceFile: ts.SourceFile, syntaxError: string | undefined): MeasuredFile {
    const table = new LineTable(sourceFile);
    const { totals } = table;
    const found = syntaxError === undefined ? findUnits(sourceFile) : [];
    const failure = syntaxError ?? duplicateName(found);
    if (failure !== undefined) return { relativePath, totals, units: [], outside: totals, unattributed: noLines(), failure };

    const attribution = attributeLines(table, found);
    if (!isComplete(table, attribution)) throw new InternalError(`行の帰属の合計が合いません：${relativePath}`);
    const units = found.map((f) => {
      const unit: Unit = { signature: `${relativePath}#${f.name}`, relativePath, name: f.name, start: f.start, end: f.end, lines: attribution.owned.get(f)! };
      for (const declaration of f.declarations) this.unitsByDeclaration.set(declaration, unit);
      if (f.member) {
        const members = this.membersByClass.get(f.member.of) ?? new Map<string, Unit>();
        this.membersByClass.set(f.member.of, members.set(f.member.key, unit));
      }
      return unit;
    });
    units.sort((a, b) => compareText(a.signature, b.signature));
    const { outside, unattributed } = attribution;
    const parsed: ParsedFile = { relativePath, totals, units, outside, unattributed, failure: undefined, sourceFile, table };
    this.parsedBySourceFile.set(sourceFile, parsed);
    return parsed;
  }

  /** 宣言そのものが単位なら、その単位。 */
  unitOf(declaration: ts.Node): Unit | undefined {
    return this.unitsByDeclaration.get(declaration);
  }

  /** 最上位のクラスのメンバー（`constructor` や `render`）の単位。 */
  memberUnit(classNode: ts.Node, key: string): Unit | undefined {
    return this.membersByClass.get(classNode)?.get(key);
  }

  /** 節を含む単位。単位の外なら undefined。 */
  unitAround(node: ts.Node): Unit | undefined {
    const position = node.getStart();
    return this.fileOf(node)?.units.find((u) => u.start <= position && position < u.end);
  }

  /** 節のある、解析できたファイル。 */
  fileOf(node: ts.Node): ParsedFile | undefined {
    return this.parsedBySourceFile.get(node.getSourceFile());
  }

  originOf(node: ts.Node): Origin {
    return this.locate(node).origin;
  }

  /** 除外したファイルの中の節なら、そのファイルの相対パス。 */
  excludedPathOf(node: ts.Node): string | undefined {
    const { origin, relativePath } = this.locate(node);
    return origin === "EXCLUDED" ? relativePath : undefined;
  }

  private locate(node: ts.Node): { origin: Origin; relativePath: string } {
    const sourceFile = node.getSourceFile();
    let located = this.origins.get(sourceFile);
    if (!located) {
      const file = compilerPath(sourceFile.fileName);
      const source = this.pathsByOrigin.SOURCE.get(file);
      const excluded = this.pathsByOrigin.EXCLUDED.get(file);
      located = source !== undefined ? { origin: "SOURCE", relativePath: source } : excluded !== undefined ? { origin: "EXCLUDED", relativePath: excluded } : { origin: "OUTSIDE", relativePath: file };
      this.origins.set(sourceFile, located);
    }
    return located;
  }

  /**
   * 名前の指す記号。取り込んだ名前は、取り込む先の記号にする。
   * 省略記法（`{ load }`）の名前は、プロパティではなく、その値の記号にする。
   */
  symbolOf(name: ts.Node): ts.Symbol | undefined {
    if (!this.symbols.has(name)) {
      const symbol = ts.isShorthandPropertyAssignment(name.parent) ? this.checker.getShorthandAssignmentValueSymbol(name.parent) : this.checker.getSymbolAtLocation(name);
      this.symbols.set(name, this.withoutAlias(symbol));
    }
    return this.symbols.get(name);
  }

  /** たくさんの名前の記号を、まとめて尋ねておく（1 つずつ尋ねるより速い）。 */
  prepareSymbols(names: readonly ts.Node[]): void {
    const unknown = names.filter((name) => !this.symbols.has(name) && !ts.isShorthandPropertyAssignment(name.parent));
    if (unknown.length === 0) return;
    try {
      for (const [i, symbol] of this.checker.getSymbolAtLocation(unknown).entries()) this.symbols.set(unknown[i]!, this.withoutAlias(symbol));
    } catch {
      // まとめて答えられなければ、使うときに 1 つずつ尋ねる。
    }
  }

  withoutAlias(symbol: ts.Symbol | undefined): ts.Symbol | undefined {
    return symbol && (symbol.flags & ts.SymbolFlags.Alias) !== 0 ? this.checker.getAliasedSymbol(symbol) : symbol;
  }

  /** 名前の指す宣言。 */
  declarationsAt(name: ts.Node): ts.Declaration[] {
    return declarationsOf(this.symbolOf(name));
  }

  /** モジュールの書き方（`"./x"`）の先の、名前つきのエクスポートの宣言。 */
  exportedDeclarations(specifier: ts.Expression, name: string): ts.Declaration[] {
    const module = this.checker.getSymbolAtLocation(specifier);
    const exported = module && [...this.checker.getExportsOfModule(module)].find((s) => s.name === name);
    return declarationsOf(this.withoutAlias(exported));
  }

  isAny(node: ts.Node): boolean {
    return (this.checker.getTypeAtLocation(node).flags & ts.TypeFlags.Any) !== 0;
  }
}

/** 記号の宣言の節。 */
export function declarationsOf(symbol: ts.Symbol | undefined): ts.Declaration[] {
  return (symbol?.declarations ?? []).map((handle) => handle.resolve()).filter((d) => d !== undefined);
}

/** コンパイラが使う形（`/` 区切り）の絶対パス。 */
function compilerPath(file: string): string {
  return path.resolve(file).split(path.sep).join("/");
}

/** 同じ名前の関数が 2 つある（コンパイルの誤りになる）と、どちらを指すのか決められない。 */
function duplicateName(units: readonly FoundUnit[]): string | undefined {
  const names = new Set<string>();
  for (const { name } of units) {
    if (names.has(name)) return `同じ名前の関数が 2 つあります：${name}`;
    names.add(name);
  }
  return undefined;
}
