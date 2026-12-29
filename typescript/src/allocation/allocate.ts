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
import type { Visit } from "../reach/reach.ts";
import type { PlatformRule } from "../definition/platform.ts";
import type { MeasuredFile } from "../source/codebase.ts";
import { PlatformMatcher } from "./platform.ts";
import type { PlatformUse } from "./platform.ts";

/** 複数の機能が到達した単位の行の分け方。EQUAL_REACH は等分、CALL_COUNT は機能ごとの呼び出しの数の比。 */
export const ALLOCATION_MODES = ["EQUAL_REACH", "CALL_COUNT"] as const;
export type AllocationMode = (typeof ALLOCATION_MODES)[number];

/**
 * 機能に入らない行の行き先（出力の並び）。PLATFORM は、基盤コード定義の規則に当たるもの。
 * 単位が 1 つもないファイルの行は、呼び出しで届くことがないので、未到達（UNREACHED）と分けて NO_UNIT に入れる。
 */
export const BUCKETS = ["PLATFORM", "UNREACHED", "NO_UNIT", "UNATTRIBUTED", "UNPARSED"] as const;
export type Bucket = (typeof BUCKETS)[number];

/**
 * 機能に入った行の由来。
 * - DIRECT：その機能だけが到達した単位の行。
 * - ALLOCATED：複数の機能が到達した単位の行を分けた分と、単位の外の行を比率で分けた分。
 * - IMPLICIT：単位のないファイルの行のうち、使う単位から機能を決めた分。
 */
export type ShareKind = "DIRECT" | "ALLOCATED" | "IMPLICIT";

/** 行の書いてあるところ。IN_DECLARATION は、単位のないファイルの宣言か文言。 */
export const LINE_SCOPES = ["IN_UNIT", "IN_DECLARATION", "OUTSIDE_UNIT", "UNATTRIBUTED", "WHOLE_FILE"] as const;
export type LineScope = (typeof LINE_SCOPES)[number];

/** 行の行き先。機能か枠のどちらか 1 つだけを持つ。PLATFORM は規則ごとに分ける。 */
interface Target {
  featureId: string | null;
  bucket: Bucket | null;
  /** PLATFORM のときの、当たった規則。 */
  ruleId: string | null;
}

/** 按分の明細。どの行が、どこへ、どれだけ入ったか。 */
export interface Share extends Target {
  relativePath: string;
  /** 行の持ち主の単位か宣言。どちらでもない行なら null。 */
  signature: string | null;
  /** 枠へ入ったなら null。 */
  kind: ShareKind | null;
  scope: LineScope;
  lines: LineShares;
}

export interface FeatureScale {
  featureId: string;
  /** 由来ごとの行。 */
  byKind: Record<ShareKind, LineShares>;
  /** 由来ごとの行の和。 */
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
  mode: AllocationMode;
  /** 機能（ID の順）、枠の順。同じ行き先の中は、相対パス・シグネチャ・行のあるところ・規則の順。 */
  shares: Share[];
  /** ID の順。 */
  features: FeatureScale[];
  buckets: Record<Bucket, LineShares>;
  /** 基盤コード定義の規則ごとの、当たったもの（書いた順）。 */
  platform: PlatformUse[];
  /** 未到達の code・comment・blank の多い順、相対パスの順。 */
  unreachedFiles: UnreachedFile[];
  /** 全体総量。行き先からではなく、ファイルの行から数える。 */
  totals: LineCounts;
}

export interface AllocationInput {
  mode: AllocationMode;
  featureIds: readonly string[];
  files: readonly MeasuredFile[];
  declarations: readonly DeclarationLines[];
  visits: readonly Visit[];
  platformRules: readonly PlatformRule[];
}

/** すべての行を、機能と枠に割り振る。 */
export function allocate(input: AllocationInput): Allocation {
  return new Allocator(input).run();
}

/** 行の持ち主。単位か、単位のないファイルの宣言・文言。 */
interface Part {
  signature: string;
  lines: LineCounts;
  /** 行き先と重み。1 つ以上ある。 */
  targets: readonly { target: Target; weight: number }[];
}

class Allocator {
  private readonly input: AllocationInput;
  private readonly visitsByUnit: ReadonlyMap<string, readonly Visit[]>;
  private readonly declarationsByFile: ReadonlyMap<string, readonly DeclarationLines[]>;
  private readonly featureTargets: ReadonlyMap<string, Target>;
  private readonly bucketTargets = Object.fromEntries(BUCKETS.map((bucket) => [bucket, { featureId: null, bucket, ruleId: null }])) as Record<Bucket, Target>;
  private readonly matcher: PlatformMatcher;
  private readonly platformTargets: ReadonlyMap<PlatformRule, Target>;
  private readonly shares: Share[] = [];
  private readonly unreachedFiles: UnreachedFile[] = [];

  constructor(input: AllocationInput) {
    this.input = input;
    this.visitsByUnit = groupBy(input.visits, (v) => v.signature);
    this.declarationsByFile = groupBy(input.declarations, (d) => d.relativePath);
    this.featureTargets = new Map(input.featureIds.map((featureId) => [featureId, { featureId, bucket: null, ruleId: null }]));
    this.matcher = new PlatformMatcher(input.platformRules);
    this.platformTargets = new Map(input.platformRules.map((rule) => [rule, { featureId: null, bucket: "PLATFORM", ruleId: rule.ruleId }]));
  }

  run(): Allocation {
    const { mode, files } = this.input;
    const totals = noLines();
    for (const file of files) {
      addLines(totals, file.totals);
      this.allocateFile(file);
    }
    return {
      mode,
      shares: this.shares.sort(compareShares),
      features: this.featureScales(),
      buckets: this.bucketTotals(),
      platform: this.platformUses(),
      unreachedFiles: this.unreachedFiles.sort((a, b) => compareAmounts(b.unreached, a.unreached) || compareText(a.relativePath, b.relativePath)),
      totals,
    };
  }

  private allocateFile(file: MeasuredFile): void {
    const { relativePath, units } = file;
    const rule = this.matcher.ruleForFile(relativePath);
    if (rule || file.failure !== undefined) {
      this.give(rule ? this.platformTargets.get(rule)! : this.bucketTargets.UNPARSED, { relativePath, signature: null, kind: null, scope: "WHOLE_FILE", lines: shareOf(file.totals) });
      return;
    }
    this.give(this.bucketTargets.UNATTRIBUTED, { relativePath, signature: null, kind: null, scope: "UNATTRIBUTED", lines: shareOf(file.unattributed) });
    if (units.length === 0) this.allocateDeclarations(file);
    else this.allocateUnits(file);
  }

  private allocateUnits(file: MeasuredFile): void {
    const { relativePath, units } = file;
    const { UNREACHED } = this.bucketTargets;
    const unreachedUnits: string[] = [];
    const parts = units.map(({ name, lines, signature }): Part => {
      const rule = this.matcher.ruleForUnit(signature);
      if (rule) return { signature, lines, targets: [{ target: this.platformTargets.get(rule)!, weight: 1 }] };
      const visits = this.visitsByUnit.get(signature) ?? [];
      if (visits.length === 0) unreachedUnits.push(name);
      const targets = visits.map((visit) => ({ target: this.featureTarget(visit.featureId), weight: this.weightOf(visit) }));
      return { signature, lines, targets: targets.length > 0 ? targets : [{ target: UNREACHED, weight: 1 }] };
    });
    const kindOf = (part?: Part): ShareKind => (part?.targets.length === 1 ? "DIRECT" : "ALLOCATED");
    const unreached = this.distribute(relativePath, parts, file.outside, { rest: UNREACHED, scope: "IN_UNIT", kindOf }).get(UNREACHED);
    if (unreached && !isNothing(unreached)) this.unreachedFiles.push({ relativePath, unreached, code: file.totals.code, unitCount: units.length, unreachedUnits });
  }

  /** 単位のないファイルでは、宣言と文言を単位の代わりに使う。呼び出しではないので、按分の方式によらず等分する。 */
  private allocateDeclarations(file: MeasuredFile): void {
    const { relativePath } = file;
    const { NO_UNIT } = this.bucketTargets;
    const parts = (this.declarationsByFile.get(relativePath) ?? []).map(({ name, lines, usedBy }): Part => {
      const users = new Set([...usedBy].flatMap((signature) => this.visitsByUnit.get(signature) ?? []).map((visit) => visit.featureId));
      const targets = [...users].map((featureId) => ({ target: this.featureTarget(featureId), weight: 1 }));
      return { signature: `${relativePath}#${name}`, lines, targets: targets.length > 0 ? targets : [{ target: NO_UNIT, weight: 1 }] };
    });
    this.distribute(relativePath, parts, withoutParts(file, parts), { rest: NO_UNIT, scope: "IN_DECLARATION", kindOf: () => "IMPLICIT" });
  }

  /**
   * 1 つのファイルの行を分ける。parts の行はその行き先に重みの比で分け、outside の行は、parts の行が各行き先に入った
   * 比率で、行の種類ごとに分ける。比率の元がない行は、どの機能のものとも決められないので rest に入れる。
   * 行き先ごとの、入れた行の合計を返す。
   */
  private distribute(
    relativePath: string,
    parts: readonly Part[],
    outside: LineCounts,
    { rest, scope, kindOf }: { rest: Target; scope: LineScope; kindOf: (part?: Part) => ShareKind },
  ): ReadonlyMap<Target, LineShares> {
    const all = noLines();
    const received = new Map<Target, LineShares>([[rest, noShares()]]);
    for (const part of parts) {
      addLines(all, part.lines);
      const sum = part.targets.reduce((n, { weight }) => n + weight, 0);
      for (const { target, weight } of part.targets) {
        const lines = shareOf(part.lines, Fraction.of(weight, sum));
        this.give(target, { relativePath, signature: part.signature, kind: kindOf(part), scope, lines });
        if (!received.has(target)) received.set(target, noShares());
        addShares(received.get(target)!, lines);
      }
    }

    /** 比率の元にする行の種類。同じ種類の行が parts になければ、code で代える。 */
    const baseOf = (kind: LineKind) => [kind, "code" as const].find((base) => all[base] > 0);
    for (const [target, inParts] of received) {
      const lines = noShares();
      for (const kind of LINE_KINDS) {
        const base = baseOf(kind);
        if (base) lines[kind] = inParts[base].times(Fraction.of(outside[kind], all[base]));
        else if (target === rest) lines[kind] = Fraction.of(outside[kind]);
      }
      this.give(target, { relativePath, signature: null, kind: kindOf(), scope: "OUTSIDE_UNIT", lines });
      addShares(inParts, lines);
    }
    return received;
  }

  private give(target: Target, share: Omit<Share, keyof Target>): void {
    if (!isNothing(share.lines)) this.shares.push({ ...target, ...share, kind: target.featureId === null ? null : share.kind });
  }

  private featureTarget(featureId: string): Target {
    const target = this.featureTargets.get(featureId);
    if (!target) throw new InternalError(`定義にない機能に到達しています：${featureId}`);
    return target;
  }

  /** 起点は、機能の中から呼ばれていなくても画面を開けば動くので、呼び出し 1 つ分を足す。 */
  private weightOf({ callCount, isEntrypoint }: Visit): number {
    return this.input.mode === "EQUAL_REACH" ? 1 : callCount + (isEntrypoint ? 1 : 0);
  }

  private featureScales(): FeatureScale[] {
    const sharesByFeature = groupBy(this.shares, (s) => s.featureId);
    const visitsByFeature = groupBy(this.input.visits, (v) => v.featureId);
    return [...this.input.featureIds].sort(compareText).map((featureId) => {
      const byKind: Record<ShareKind, LineShares> = { DIRECT: noShares(), ALLOCATED: noShares(), IMPLICIT: noShares() };
      const total = noShares();
      for (const { kind, lines } of sharesByFeature.get(featureId) ?? []) {
        addShares(byKind[kind!], lines);
        addShares(total, lines);
      }
      return { featureId, byKind, total, reachedUnits: visitsByFeature.get(featureId)?.length ?? 0 };
    });
  }

  private bucketTotals(): Record<Bucket, LineShares> {
    const totals = Object.fromEntries(BUCKETS.map((bucket) => [bucket, noShares()])) as Record<Bucket, LineShares>;
    for (const { bucket, lines } of this.shares) if (bucket !== null) addShares(totals[bucket], lines);
    return totals;
  }

  private platformUses(): PlatformUse[] {
    const sharesByRule = groupBy(this.shares, (s) => s.ruleId);
    return this.matcher.countMatches(this.input.files).map(({ rule, matched }) => {
      const lines = noShares();
      for (const share of sharesByRule.get(rule.ruleId) ?? []) addShares(lines, share.lines);
      return { rule, matched, lines };
    });
  }
}

/** 単位のないファイルの、どの宣言にも入らない行（取り込みの文など）。 */
function withoutParts({ relativePath, outside }: MeasuredFile, parts: readonly Part[]): LineCounts {
  const rest = { ...outside };
  for (const { lines } of parts) for (const kind of LINE_KINDS) rest[kind] -= lines[kind];
  if (LINE_KINDS.some((kind) => rest[kind] < 0)) throw new InternalError(`宣言の行がファイルの行より多くなっています：${relativePath}`);
  return rest;
}

function compareShares(a: Share, b: Share): number {
  const placeOf = ({ bucket }: Share) => (bucket === null ? -1 : BUCKETS.indexOf(bucket));
  return (
    placeOf(a) - placeOf(b) ||
    compareText(a.featureId ?? "", b.featureId ?? "") ||
    compareText(a.relativePath, b.relativePath) ||
    compareText(a.signature ?? "", b.signature ?? "") ||
    LINE_SCOPES.indexOf(a.scope) - LINE_SCOPES.indexOf(b.scope) ||
    compareText(a.ruleId ?? "", b.ruleId ?? "")
  );
}

function compareAmounts(a: LineShares, b: LineShares): number {
  for (const kind of LINE_KINDS) {
    const order = a[kind].compareTo(b[kind]);
    if (order !== 0) return order;
  }
  return 0;
}
