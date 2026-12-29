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

import { LINE_KINDS, noLines } from "../core/amounts.ts";
import type { LineCounts } from "../core/amounts.ts";
import { InputError } from "../core/problems.ts";

/** 数の上限。足し合わせても、正確に表せる整数の範囲に収まるようにする。 */
const COUNT_LIMIT = 2 ** 31 - 1;

const FIX = "analyze か report で作った実行のディレクトリを、中間データを書き換えずに --run-dir に指定してください（直せなければ analyze をやり直します）。";

/** 値のある場所。 */
export interface Place {
  file: string;
  line?: number | undefined;
  item?: string | undefined;
}

export function fail(place: Place, reason: string): never {
  throw new InputError([{ reason, ...place, fix: FIX }]);
}

/** 中間データの値。人が書き換えたかもしれないので、形を確かめながら読む。 */
export class JsonValue {
  readonly place: Place;
  private readonly value: unknown;

  constructor(value: unknown, place: Place) {
    this.value = value;
    this.place = place;
  }

  static parse(text: string, place: Place): JsonValue {
    try {
      return new JsonValue(JSON.parse(text), place);
    } catch (e) {
      if (!(e instanceof SyntaxError)) throw e;
      return fail(place, "JSON として読めません");
    }
  }

  get(key: string): JsonValue {
    const { value } = this;
    if (typeof value !== "object" || value === null || !Object.hasOwn(value, key)) return this.fail(`項目 ${key} がありません`);
    const { item } = this.place;
    return new JsonValue((value as Record<string, unknown>)[key], { ...this.place, item: item === undefined ? key : `${item}.${key}` });
  }

  list(): JsonValue[] {
    if (!Array.isArray(this.value)) return this.fail("並びではありません");
    return this.value.map((value, i) => new JsonValue(value, { ...this.place, item: `${this.place.item ?? ""}[${i}]` }));
  }

  text(): string {
    return typeof this.value === "string" ? this.value : this.fail("文字列ではありません");
  }

  /** null なら undefined。 */
  optionalText(): string | undefined {
    return this.value === null ? undefined : this.text();
  }

  oneOf<T extends string>(names: readonly T[]): T {
    return names.find((name) => name === this.value) ?? this.fail(`${names.join("・")} のどれかではありません`);
  }

  flag(): boolean {
    return typeof this.value === "boolean" ? this.value : this.fail("true か false ではありません");
  }

  count(): number {
    const { value } = this;
    if (typeof value === "number" && Number.isInteger(value) && value >= 0 && value <= COUNT_LIMIT) return value;
    return this.fail(`0 以上 ${COUNT_LIMIT} 以下の整数ではありません`);
  }

  lines(): LineCounts {
    const lines = noLines();
    for (const kind of LINE_KINDS) lines[kind] = this.get(kind).count();
    return lines;
  }

  fail(reason: string): never {
    return fail(this.place, reason);
  }
}
