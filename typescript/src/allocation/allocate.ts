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
import type { DeclarationLines } from "../analysis/declarationLines.ts";
import { LINE_KINDS, addLines, addShares, isNothing, noLines, noShares, shareOf } from "../core/amounts.ts";
import type { LineCounts, LineKind, LineShares } from "../core/amounts.ts";
import { Fraction } from "../core/fraction.ts";
import { InternalError } from "../core/problems.ts";
import { compareText, groupBy } from "../core/text.ts";
import type { Reach } from "../reach/reach.ts";
import type { MeasuredFile } from "../source/codebase.ts";

/** 按分の方式の名前。到達した機能の数で等しく分ける。 */
export const ALLOCATION_MODE = "EQUAL_REACH";

/**
 * 機能に入らない行の行き先（出力の並び）。
 * 単位が 1 つもないファイルの行は、呼び出しで届くことがないので、未到達（UNREACHED）と分けて NO_UNIT に入れる。
 */
export const BUCKETS = ["UNREACHED", "NO_UNIT", "UNATTRIBUTED", "UNPARSED"] as const;
export type Bucket = (typeof BUCKETS)[number];

/** 機能に入った行の由来。 */
const SOURCES = ["direct", "shared", "implicit"] as const;
type Source = (typeof SOURCES)[number];

export interface FeatureScale {
  featureId: string;
  /** その機能だけが到達した単位の行。 */
  direct: LineShares;
  /** 複数の機能が到達した単位の行の等分と、単位の外の行を比率で分けた分。 */
  shared: LineShares;
  /** 単位のないファイルの行のうち、使う単位から機能を決めた分。 */
  implicit: LineShares;
  /** 上の 3 つの和。 */
  total: LineShares;
  reachedUnits: number;
}

/** 未到達の行があるファイル。 */
export interface UnreachedFile {
  relativePath: string;
  unreached: LineShares;
  /** ファイル全体の code の行の数。 */
  code: number;
  unitCount: number;
  /** どの機能も到達しない単位の名前（名前の順）。 */
  unreachedUnits: string[];
}

export interface Allocation {
  /** ID の順。 */
  features: FeatureScale[];
  buckets: Record<Bucket, LineShares>;
  /** 未到達の code・comment・blank の多い順、相対パスの順。 */
  unreachedFiles: UnreachedFile[];
  /** 全体総量。行き先からではなく、ファイルの行から数える。 */
  totals: LineCounts;
}

export interface AllocationInput {
  featureIds: readonly string[];
  files: readonly MeasuredFile[];
  declarations: readonly DeclarationLines[];
  reach: Reach;
}

/** 行の持ち主。単位か、単位のないファイルの宣言・文言。 */
interface Part {
  name: string;
  lines: LineCounts;
  /** 等分する機能。空なら、どの機能のものでもない。 */
  features: readonly string[];
}

/** すべての行を、機能と枠に割り振る。 */
export function allocate({ featureIds, files, declarations, reach }: AllocationInput): Allocation {
  const features = new Map(
    [...featureIds].sort(compareText).map((id) => [id, { direct: noShares(), shared: noShares(), implicit: noShares() } satisfies Record<Source, LineShares>]),
  );
  const buckets: Record<Bucket, LineShares> = { UNREACHED: noShares(), NO_UNIT: noShares(), UNATTRIBUTED: noShares(), UNPARSED: noShares() };
  const totals = noLines();
  const unreachedFiles: UnreachedFile[] = [];
  const declarationsByFile = groupBy(declarations, (d) => d.relativePath);

  const give = (featureId: string, source: Source, shares: LineShares): void => {
    const feature = features.get(featureId);
    if (!feature) throw new InternalError(`定義にない機能に到達しています：${featureId}`);
    addShares(feature[source], shares);
  };

  for (const file of files) {
    const { relativePath, units } = file;
    addLines(totals, file.totals);
    if (file.failure !== undefined) {
      addShares(buckets.UNPARSED, shareOf(file.totals));
      continue;
    }
    addShares(buckets.UNATTRIBUTED, shareOf(file.unattributed));

    if (units.length === 0) {
      // 宣言と文言を、単位の代わりに使う。
      const parts = (declarationsByFile.get(relativePath) ?? []).map(({ name, lines, usedBy }): Part => ({ name, lines, features: featuresUsing(usedBy, reach) }));
      const { given, rest } = distribute(parts, withoutParts(file, parts));
      for (const { featureId, shares } of given) give(featureId, "implicit", shares);
      addShares(buckets.NO_UNIT, rest);
      continue;
    }

    const parts = units.map(({ name, lines, signature }): Part => ({ name, lines, features: reach.featuresByUnit.get(signature) ?? [] }));
    const { given, rest } = distribute(parts, file.outside);
    for (const { featureId, isWhole, shares } of given) give(featureId, isWhole ? "direct" : "shared", shares);
    addShares(buckets.UNREACHED, rest);
    if (!isNothing(rest)) {
      unreachedFiles.push({
        relativePath,
        unreached: rest,
        code: file.totals.code,
        unitCount: units.length,
        unreachedUnits: parts.filter((p) => p.features.length === 0).map((p) => p.name),
      });
    }
  }

  return {
    features: [...features].map(([featureId, sources]) => {
      const total = noShares();
      for (const source of SOURCES) addShares(total, sources[source]);
      return { featureId, ...sources, total, reachedUnits: reach.unitCounts.get(featureId) ?? 0 };
    }),
    buckets,
    unreachedFiles: unreachedFiles.sort((a, b) => compareAmounts(b.unreached, a.unreached) || compareText(a.relativePath, b.relativePath)),
    totals,
  };
}

/** 単位のどれかに到達した機能。 */
function featuresUsing(signatures: Iterable<string>, reach: Reach): string[] {
  return [...new Set([...signatures].flatMap((signature) => reach.featuresByUnit.get(signature) ?? []))];
}

/** 単位のないファイルの、どの宣言にも入らない行（取り込みの文など）。 */
function withoutParts({ relativePath, outside }: MeasuredFile, parts: readonly Part[]): LineCounts {
  const rest = { ...outside };
  for (const { lines } of parts) for (const kind of LINE_KINDS) rest[kind] -= lines[kind];
  if (LINE_KINDS.some((kind) => rest[kind] < 0)) throw new InternalError(`宣言の行がファイルの行より多くなっています：${relativePath}`);
  return rest;
}

/** 機能に渡す分。isWhole は、1 つの機能だけのものとして単位の行を丸ごと渡したか。 */
interface Given {
  featureId: string;
  isWhole: boolean;
  shares: LineShares;
}

/**
 * 1 つのファイルの行を分ける。parts の行はその機能で等分し、outside の行は、parts の行が各行き先に入った比率で、
 * 行の種類ごとに分ける。rest は、どの機能のものでもない分。
 */
function distribute(parts: readonly Part[], outside: LineCounts): { given: Given[]; rest: LineShares } {
  const given: Given[] = [];
  const rest = noShares();
  const all = noLines();
  const owned = new Map<string, LineShares>();
  for (const { lines, features } of parts) {
    addLines(all, lines);
    if (features.length === 0) addShares(rest, shareOf(lines));
    for (const featureId of features) {
      const shares = shareOf(lines, features.length);
      given.push({ featureId, isWhole: features.length === 1, shares });
      if (!owned.has(featureId)) owned.set(featureId, noShares());
      addShares(owned.get(featureId)!, shares);
    }
  }

  /** 比率の元にする行の種類。同じ種類の行が parts になければ、code で代える。 */
  const baseOf = (kind: LineKind) => [kind, "code" as const].find((base) => all[base] > 0);
  const portionOf = (part: LineShares, withoutBase: LineCounts): LineShares => {
    const portion = shareOf(withoutBase);
    for (const kind of LINE_KINDS) {
      const base = baseOf(kind);
      if (base) portion[kind] = part[base].times(Fraction.of(outside[kind], all[base]));
    }
    return portion;
  };
  for (const [featureId, shares] of owned) given.push({ featureId, isWhole: false, shares: portionOf(shares, noLines()) });
  // 比率の元がない行は、どの機能のものとも決められない。
  addShares(rest, portionOf(rest, outside));
  return { given, rest };
}

function compareAmounts(a: LineShares, b: LineShares): number {
  for (const kind of LINE_KINDS) {
    const order = a[kind].compareTo(b[kind]);
    if (order !== 0) return order;
  }
  return 0;
}
