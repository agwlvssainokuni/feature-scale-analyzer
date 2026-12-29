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
import { LineCounter, Parser, isAlias, isCollection, isMap, isPair, isScalar, isSeq, parseAllDocuments, visit } from "yaml";
import type { CST, Document, Node, YAMLMap } from "yaml";
import { InputError } from "../core/problems.ts";
import type { Problem } from "../core/problems.ts";

/** 入れ子の深さの上限。 */
const DEPTH_LIMIT = 64;

/** 定義のファイルの中の値の 1 つ。どこに書いてあるか（項目と行）を持ち、形の誤りをその場所つきで集める。 */
export class Entry {
  /** 定義の中の場所（`features[0].entrypoints[1]` など）。最上位は空。 */
  readonly item: string;
  readonly line: number | undefined;
  private readonly node: Node | null;
  private readonly source: Source;

  constructor(source: Source, node: Node | null, item: string, line: number | undefined) {
    this.source = source;
    this.node = node;
    this.item = item;
    this.line = source.lineOf(node) ?? line;
  }

  report(reason: string, fix: string): undefined {
    this.source.problems.push({ reason, fix, file: this.source.name, line: this.line, item: this.item || "(最上位)" });
    return undefined;
  }

  /** 書いたままの文字列。文字列でなければ undefined。 */
  get string(): string | undefined {
    return isScalar(this.node) && typeof this.node.value === "string" ? this.node.value : undefined;
  }

  /** 書いたままの数。`1.10` のような書き方を保つため、数の値ではなく文を返す。数でなければ undefined。 */
  get numberText(): string | undefined {
    return isScalar(this.node) && typeof this.node.value === "number" ? this.node.source : undefined;
  }

  /** 値を書いていないか、null を書いたか。 */
  get isNull(): boolean {
    return this.node === null || (isScalar(this.node) && this.node.value === null);
  }

  /** 並びの要素。並びでなければ undefined。 */
  get elements(): Entry[] | undefined {
    if (!isSeq(this.node)) return undefined;
    return this.node.items.map((element, i) => new Entry(this.source, element as Node | null, `${this.item}[${i}]`, this.line));
  }

  /** 対応表の、キーと値の組。対応表でなければ undefined。 */
  get fields(): Fields | undefined {
    return isMap(this.node) ? new Fields(this.source, this.node, this) : undefined;
  }
}

/** 対応表の中身。 */
export class Fields {
  /** キーの順に、値の場所。 */
  readonly entries: ReadonlyMap<string, Entry>;

  constructor(source: Source, map: YAMLMap, owner: Entry) {
    const prefix = owner.item === "" ? "" : `${owner.item}.`;
    this.entries = new Map(
      map.items.map((pair) => {
        const key = isScalar(pair.key) ? String(pair.key.value) : "(キー)";
        const keyLine = source.lineOf(pair.key as Node | null);
        return [key, new Entry(source, pair.value as Node | null, prefix + key, keyLine)];
      }),
    );
  }

  get(key: string): Entry | undefined {
    return this.entries.get(key);
  }

  /** 使えるキーでないものを誤りにする。hints は、間違えやすいキーごとの直し方。 */
  allowOnly(keys: readonly string[], hints: Readonly<Record<string, string>> = {}): void {
    for (const [key, entry] of this.entries) {
      if (!keys.includes(key)) entry.report(`知らないキー ${key} があります`, hints[key] ?? `使えるキーは ${keys.join("・")} です。`);
    }
  }
}

/** 形式の版が、読める 1 系のものかを確かめる。 */
export function checkSchemaVersion(fields: Fields): void {
  const version = fields.get("schemaVersion");
  if (version && !/^1(\.[0-9]+)*$/.test(version.string ?? version.numberText ?? "")) {
    version.report("schemaVersion が 1 系の版（1・1.0 など）ではありません", 'schemaVersion には "1.0" を書いてください。');
  }
}

class Source {
  /** 誤りの文に出すファイルの名前。 */
  readonly name: string;
  readonly problems: Problem[] = [];
  readonly lines = new LineCounter();

  constructor(name: string) {
    this.name = name;
  }

  lineOf(node: Node | null | undefined): number | undefined {
    return node?.range ? this.lineAt(node.range[0]) : undefined;
  }

  lineAt(offset: number): number {
    return this.lines.linePos(offset).line;
  }

  add(reason: string, fix: string, line?: number): void {
    this.problems.push({ reason, fix, file: this.name, line });
  }

  throwIfAny(): void {
    if (this.problems.length === 0) return;
    // 行の決まらないものを先に、あとは行の順に並べる。
    throw new InputError(this.problems.toSorted((a, b) => (a.line ?? 0) - (b.line ?? 0)));
  }
}

/**
 * 定義の本文を YAML（JSON を含む）として読み、read で中身を取り出す。
 * 決まった形にだけ読めばよいので、値の使い回しや型の指定など、形をわかりにくくする書き方は先に誤りにする。
 * 誤りは段ごとに集め、InputError で投げる。
 */
export function readDocument<T>(text: string, name: string, format: "YAML" | "JSON", read: (root: Entry) => T): T {
  const source = new Source(name);
  if (format === "JSON") {
    try {
      JSON.parse(text);
    } catch (e) {
      source.add(`JSON として読めません：${firstLine((e as Error).message)}`, "JSON の書き方を直してください。");
      source.throwIfAny();
    }
  }
  checkTokens(source, text);
  const documents: Document[] = [...parseAllDocuments(text, { prettyErrors: false })];
  const [document, second] = documents;
  for (const error of documents.flatMap((d) => d.errors)) {
    const reason = error.code === "DUPLICATE_KEY" ? "同じキーが重なっています" : `${format} として読めません：${firstLine(error.message)}`;
    source.add(reason, `${format} の書き方を直してください。`, source.lineAt(error.pos[0]));
  }
  if (second) {
    source.add("2 つめ以降の文書は使えません", "--- で区切った 2 つめ以降の文書を除き、1 つの文書にしてください。", source.lineOf(second.contents) ?? source.lineAt(second.range?.[0] ?? 0));
  }
  if (document) rejectIndirections(source, document);
  source.throwIfAny();

  const result = read(new Entry(source, document?.contents ?? null, "", undefined));
  source.throwIfAny();
  return result;
}

/**
 * 字句の並びの段階で、深すぎる入れ子と %TAG の指示を誤りにする。
 * 深すぎる入れ子は、値を組み立てる段では呼び出しの深さの上限に当たるので、その前に確かめて止める。
 */
function checkTokens(source: Source, text: string): void {
  const tokens = [...new Parser(source.lines.addNewLine).parse(text)];
  for (const token of tokens) {
    if (token.type === "directive" && /^%TAG\b/.test(token.source)) source.add("%TAG の指示は使えません", "%TAG の行を除いてください。", source.lineAt(token.offset));
  }
  const waiting: { token: CST.Token; depth: number }[] = tokens.map((token) => ({ token, depth: 0 }));
  for (let next = waiting.pop(); next; next = waiting.pop()) {
    const { token, depth } = next;
    if (token.type === "document" && token.value) waiting.push({ token: token.value, depth });
    if (!("items" in token)) continue;
    if (depth >= DEPTH_LIMIT) {
      source.add(`入れ子が ${DEPTH_LIMIT} 段を超えています`, "入れ子を浅くしてください。", source.lineAt(token.offset));
      source.throwIfAny();
    }
    for (const { key, value } of token.items) {
      for (const inner of [key, value]) if (inner) waiting.push({ token: inner, depth: depth + 1 });
    }
  }
}

/** アンカー・別名・タグ・マージキーを誤りにする。 */
function rejectIndirections(source: Source, document: Document): void {
  visit(document, (_key, node) => {
    if (isPair(node)) {
      if (isScalar(node.key) && node.key.value === "<<") {
        source.add("マージキー（<<）は使えません", "<< を除き、値をそのまま書いてください。", source.lineOf(node.key));
      }
      return;
    }
    const line = source.lineOf(node as Node);
    if (isAlias(node)) {
      source.add(
        "別名（*）は使えません",
        '* で始まる値（ルートの * や、除外のパターンの **/a.ts など）は、"*" のように引用符で囲んで書いてください。別名なら、除いて値をそのまま書いてください。',
        line,
      );
      return;
    }
    if (!isScalar(node) && !isCollection(node)) return;
    if (node.anchor !== undefined) source.add("アンカー（&）は使えません", "アンカーを除き、値をそのまま書いてください。", line);
    if (node.tag !== undefined) source.add("タグ（!）は使えません", "タグを除いてください。", line);
  });
}

function firstLine(message: string): string {
  return message.split(/\r?\n/, 1)[0]!;
}
