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
import { BUCKETS } from "../allocation/allocate.ts";
import type { Allocation, AllocationMode, Bucket } from "../allocation/allocate.ts";
import type { Reconciliation } from "../allocation/reconcile.ts";
import type { CallGraph, UnresolvedCall } from "../analysis/callGraph.ts";
import { CALLEE_LIMIT, UNRESOLVED_REASONS } from "../analysis/callees.ts";
import type { UnresolvedReason } from "../analysis/callees.ts";
import { PASSING_LIMIT } from "../analysis/declared.ts";
import { RETURN_LIMIT } from "../analysis/tracer.ts";
import { LINE_KINDS } from "../core/amounts.ts";
import type { LineShares } from "../core/amounts.ts";
import { formatHundredths } from "../core/fraction.ts";
import { groupBy, visible } from "../core/text.ts";
import type { Definition } from "../definition/definition.ts";
import { unusedGlobWarning } from "../project/glob.ts";
import type { ProjectScan } from "../project/scan.ts";
import { screenNames } from "../reach/coverage.ts";
import type { RouteCoverage } from "../reach/coverage.ts";
import { describeEntryWarning } from "../reach/entrypoints.ts";
import type { EntryWarning } from "../reach/entrypoints.ts";
import type { MeasuredFile } from "../source/codebase.ts";
import { MarkdownWriter, codeSpan, number, text } from "./markdown.ts";
import { UNRESOLVED_FILE } from "./results.ts";
import { formatTime } from "./runDirectory.ts";

/** ツールの版。結果の数え方が変わったことを、レポートから分かるようにする。 */
export const TOOL_VERSION = "0.0.0";

/** 未解決の呼び出しを、理由ごとにレポートに載せる数。全件は JSON に書く。 */
export const SHOWN_CALLS = 50;

/** レポートに書く、1 回の実行の結果。 */
export interface RunResult {
  runId: string;
  startedAt: Date;
  definition: Definition;
  scan: Pick<ProjectScan, "globUses" | "followedConfigs" | "warnings">;
  files: readonly MeasuredFile[];
  graph: CallGraph;
  entryWarnings: readonly EntryWarning[];
  coverage: RouteCoverage;
  allocation: Allocation;
  reconciliation: Reconciliation;
  /** 式と読まれないように、先頭に `'` を付けた CSV の値があったか。 */
  csvGuarded: boolean;
}

const BUCKET_NAMES: Readonly<Record<Bucket, string>> = {
  PLATFORM: "基盤",
  UNREACHED: "未到達",
  NO_UNIT: "単位なし",
  UNATTRIBUTED: "未帰属",
  UNPARSED: "解析不可",
};

/** 機能に入った行の由来（表の列の並び）。 */
const KINDS = ["DIRECT", "ALLOCATED", "IMPLICIT"] as const;

const MODE_NOTES: Readonly<Record<AllocationMode, string>> = {
  EQUAL_REACH: "単位の行は到達した機能の数で等分し",
  CALL_COUNT: "単位の行は、機能ごとの呼び出しの数（その機能がたどる呼び出しのうち、その単位を呼ぶもの。起点には 1 を足す）の比で分け",
};

const FLOW_LIMITS = `経由 ${PASSING_LIMIT} 段・戻り値 ${RETURN_LIMIT} 段・候補 ${CALLEE_LIMIT} 件`;

/** 理由の名前だけでは結果への影響が分からないものの説明。 */
const REASON_NOTES: Partial<Record<UnresolvedReason, string>> = {
  NO_VALUE_FLOW:
    "呼び出し先（引数・変数・プロパティ・型のメンバーなど）へ関数の値が流れ込む場所が、ソースの中に見つからないか、出どころがすべてたどれなかった呼び出しです。辺は作っていません。",
  PARTIAL_FLOW:
    "見つかった候補の単位への辺は作りました（到達に入っています）。ただし流れ込む値の一部の出どころがたどれなかったので、ほかの呼び出し先がある可能性があります。",
  FLOW_LIMIT: `値の流れのたどりが上限（${FLOW_LIMITS}）に当たった呼び出しです。広げた候補への辺は作らず、広げる前に決まっていた辺だけを残しました。`,
};

const shown = (shares: LineShares) => LINE_KINDS.map((kind) => shares[kind].toDisplay());
const exact = (shares: LineShares) => LINE_KINDS.map((kind) => shares[kind].toString());

/** `report.md` の中身。実行 ID と開始時刻の行のほかは、同じ入力なら同じになる。 */
export function renderReport(result: RunResult): string {
  const out = new MarkdownWriter();
  out.heading(1, "機能別のコード規模");
  out.list([
    `実行 ID：${result.runId}`,
    `ツールの版：${TOOL_VERSION}`,
    `開始時刻（UTC）：${formatTime(result.startedAt)}`,
    `按分方式：${result.allocation.mode}`,
    `診断：未解決の呼び出し ${result.graph.unresolved.length} 件、解析不可のファイル ${result.files.filter((f) => f.failure !== undefined).length} 件`,
  ]);
  writeReconciliation(out, result);
  writeFeatures(out, result);
  writePlatform(out, result);
  writeBuckets(out, result);
  writeFindings(out, result);
  writeMethod(out, result);
  return out.toString();
}

function writeReconciliation(out: MarkdownWriter, { allocation: { totals }, reconciliation }: RunResult): void {
  const { isBalanced, destinations, sum, difference, roundingGaps } = reconciliation;
  const verdict = (ok: boolean) => (ok ? "OK" : "NG");
  out.heading(2, "1. 総量の整合");
  out.paragraph(
    "code・comment・blank のそれぞれで「各機能の合計 ＋ 基盤・未到達・単位なし・未帰属・解析不可の枠 ＝ 全体総量」を、丸める前の正確な分数で確かめます。差がすべて 0 なら OK です。",
  );
  out.table(
    [text("行の種類"), number("全体総量"), number("行き先の合計"), number("差"), text("判定")],
    LINE_KINDS.map((kind) => [kind, totals[kind], sum[kind].toDisplay(), difference[kind].toString(), verdict(difference[kind].isZero())]),
  );
  out.paragraph(`総合の判定：${verdict(isBalanced)}`);
  if (!isBalanced) {
    out.heading(3, "行き先ごとの合計（正確な値）");
    out.table(
      [text("行き先"), ...LINE_KINDS.map(number)],
      destinations.map(({ featureId, bucket, shares }) => [featureId ?? bucket, ...exact(shares)]),
    );
  }
  if (roundingGaps.length > 0) {
    out.paragraph("表示の値は小数第 2 位で四捨五入しているため、表示の値の和が全体総量と違う行の種類があります（整合の判定には正確な値を使っています）。");
    out.table(
      [text("行の種類"), number("表示の値の和"), number("全体総量"), number("差")],
      roundingGaps.map((gap) => [gap.kind, formatHundredths(gap.shown), gap.total, formatHundredths(gap.difference)]),
    );
  }
}

function writeFeatures(out: MarkdownWriter, { definition, allocation: { features } }: RunResult): void {
  const descriptions = new Map(definition.features.map((f) => [f.featureId, f.description ?? ""]));
  out.heading(2, "2. 機能別の規模");
  out.paragraph(
    "機能ごとの規模と内訳です。直接到達は、その機能だけが到達した単位の行です。按分で受け取った分は、複数の機能が到達した単位の行を分けた分と、単位の外の行を比率で分けた分です。暗黙の紐づけは、単位のないファイル（型・定数・文言など）の行のうち、その機能が使う宣言や文言の分です（呼び出しで到達したものではないので、分けて示します）。表の値は小数第 2 位で四捨五入しています。",
  );
  out.table(
    [text("機能"), text("説明"), ...LINE_KINDS.map(number), number("直接到達（code）"), number("按分で受け取った分（code）"), number("暗黙の紐づけ（code）"), number("到達した単位")],
    features.map((f) => [f.featureId, descriptions.get(f.featureId) ?? "", ...shown(f.total), ...KINDS.map((kind) => f.byKind[kind].code.toDisplay()), f.reachedUnits]),
  );
  out.heading(3, "内訳（正確な値）");
  out.paragraph("各行で「直接到達 ＋ 按分で受け取った分 ＋ 暗黙の紐づけ ＝ 規模」が成り立ちます。");
  out.table(
    [text("機能"), text("行の種類"), number("規模"), number("直接到達"), number("按分で受け取った分"), number("暗黙の紐づけ")],
    features.flatMap((f) => LINE_KINDS.map((kind) => [f.featureId, kind, ...[f.total, ...KINDS.map((k) => f.byKind[k])].map((shares) => shares[kind].toString())])),
  );
}

function writePlatform(out: MarkdownWriter, { allocation: { platform, buckets } }: RunResult): void {
  out.heading(2, "3. 基盤の枠");
  if (platform.length === 0) {
    out.paragraph("基盤コード定義（--platform）の規則はありません。");
    return;
  }
  out.paragraph(
    "基盤コード定義の規則に当たった行で、機能には按分していません。規則ごとの行の数です（1 つの行は、最初に当たった規則にだけ数えます。ファイルの規則を先に、同じ種類の中では書いた順に見ます）。当たった数は、規則に当たるファイルか単位の数で、先の規則に数えたものも含みます。",
  );
  out.table(
    [text("規則"), text("種類"), text("パターン"), number("当たった数"), ...LINE_KINDS.map(number), ...LINE_KINDS.map((kind) => number(`${kind}（正確な値）`))],
    [
      ...platform.map(({ rule, matched, lines }) => [rule.ruleId, rule.kind, rule.pattern, matched, ...shown(lines), ...exact(lines)]),
      ["合計", "", "", "", ...shown(buckets.PLATFORM), ...exact(buckets.PLATFORM)],
    ],
  );
}

function writeBuckets(out: MarkdownWriter, { allocation: { buckets, unreachedFiles } }: RunResult): void {
  out.heading(2, "4. 未到達・単位なし・未帰属・解析不可の枠");
  out.list([
    "未到達：どの機能も到達しない単位の行と、単位の外の行をその比率で分けた分。",
    "単位なし：単位（関数やクラスのメンバーなど）が 1 つもないファイルの行のうち、使う機能を決められなかったもの（どこからも使わない型、起動の処理など）。",
    "未帰属：ファイル末尾のコメントと空行。",
    "解析不可：構文を解析できなかったファイルのすべての行。",
  ]);
  out.table(
    [text("枠"), ...LINE_KINDS.map(number), ...LINE_KINDS.map((kind) => number(`${kind}（正確な値）`))],
    BUCKETS.filter((bucket) => bucket !== "PLATFORM").map((bucket) => [`${BUCKET_NAMES[bucket]}（${bucket}）`, ...shown(buckets[bucket]), ...exact(buckets[bucket])]),
  );

  out.heading(3, "未到達のファイル");
  if (unreachedFiles.length === 0) {
    out.paragraph("未到達の行があるファイルはありません。");
    return;
  }
  const untouched = unreachedFiles.filter((f) => f.unreachedUnits.length === f.unitCount).length;
  out.paragraph(
    `未到達の行があるファイルは ${unreachedFiles.length} 件です（うち ${untouched} 件は、どの単位にも到達していません）。未到達の code の多い順に並べています。使っていないコードのほか、どの機能の画面からも呼ばないアプリの枠（入口や共通のレイアウトなど。基盤コード定義に書けば基盤の枠に分けられます）、機能への割り当て漏れや呼び出し先を決められなかったところ（どちらも「5. 要確認」）の先も、未到達になります。`,
  );
  out.table(
    [text("ファイル"), ...LINE_KINDS.map((kind) => number(`未到達の ${kind}`)), number("ファイルの code"), text("到達しない単位")],
    unreachedFiles.map(({ relativePath, unreached, code, unitCount, unreachedUnits }) => {
      const units = unreachedUnits.length === unitCount ? `すべて（${unitCount} 件）` : `${unitCount} 件のうち ${unreachedUnits.length} 件：${unreachedUnits.join("、")}`;
      return [relativePath, ...shown(unreached), code, units];
    }),
  );
}

function writeFindings(out: MarkdownWriter, { graph, files, entryWarnings, coverage }: RunResult): void {
  out.heading(2, "5. 要確認");
  writeUnresolved(out, graph.unresolved);

  out.heading(3, "解析できなかったファイル");
  const failed = files.flatMap(({ relativePath, failure }) => (failure === undefined ? [] : [[relativePath, failure]]));
  if (failed.length === 0) out.paragraph("解析できなかったファイルはありません。");
  else out.table([text("ファイル"), text("理由")], failed);

  out.heading(3, "起点が見つからなかった機能");
  if (entryWarnings.length === 0) out.paragraph("起点が見つからなかった機能はありません。");
  else {
    out.table(
      [text("機能"), text("起点"), text("理由")],
      entryWarnings.map((warning) => {
        const { subject, predicate } = describeEntryWarning(warning);
        return [warning.featureId, warning.text, `${subject}${predicate}`];
      }),
    );
  }

  out.heading(3, "どの機能にも割り当てていないルート");
  const { routeCount, unassigned, ignored } = coverage;
  if (routeCount === 0) out.paragraph("ルートの定義を読み取れなかったので、割り当て漏れは確かめていません。");
  else if (unassigned.length === 0) out.paragraph("どの機能にも割り当てていないルートはありません。");
  else {
    out.paragraph(
      "これらの画面だけが使うコードは、未到達に入っています。機能の entrypoints に route を足すか、わざと外すならエントリポイント定義の ignoredRoutes に書いてください。",
    );
    out.table(
      [text("パス"), text("ファイル"), number("行"), text("描く部品")],
      unassigned.map((route) => [route.path, route.relativePath, route.line, screenNames(route)]),
    );
  }
  if (ignored.length > 0) {
    out.paragraph(`わざと外したルート（ignoredRoutes）：${ignored.map(({ path, isKnown }) => `${codeSpan(path)}${isKnown ? "" : "（一致するルートがありません）"}`).join("、")}`);
  }
}

function writeUnresolved(out: MarkdownWriter, unresolved: readonly UnresolvedCall[]): void {
  out.heading(3, "未解決の呼び出し");
  if (unresolved.length === 0) {
    out.paragraph("未解決の呼び出しはありません。");
    return;
  }
  const byReason = groupBy(unresolved, (call) => call.reason);
  const reasons = UNRESOLVED_REASONS.flatMap((reason) => (byReason.has(reason) ? [[reason, byReason.get(reason)!] as const] : []));
  out.table(
    [text("理由"), number("件数")],
    reasons.map(([reason, calls]) => [reason, calls.length]),
  );
  for (const [reason, calls] of reasons) {
    out.heading(4, `${reason}（${calls.length} 件）`);
    const note = REASON_NOTES[reason];
    if (note) out.paragraph(note);
    out.table(
      [text("ファイル"), number("行"), text("呼び出し元"), text("式")],
      calls.slice(0, SHOWN_CALLS).map((call) => [call.path, call.line, call.caller, call.expression]),
    );
    if (calls.length > SHOWN_CALLS) out.paragraph(`ほかに ${calls.length - SHOWN_CALLS} 件あります（全件は ${UNRESOLVED_FILE}）。`);
  }
}

function writeMethod(out: MarkdownWriter, { allocation: { mode }, csvGuarded, graph, scan: { globUses, followedConfigs, warnings } }: RunResult): void {
  out.heading(2, "6. 算出方法");
  const items: (string | string[])[] = [
    "行の分類：物理行（LF・CRLF・CR で区切る）を、コメントの外に空白でない文字があれば code、コメントの中にだけあれば comment、どちらもなければ blank とします。文字列・テンプレートリテラル・正規表現・JSX のテキストの中の `//` はコメントとみなしません。",
    "行の帰属：各行を、単位（最上位の名前のある関数・クラスのメンバー・memo と forwardRef で包んだ関数・既定のエクスポート）の中、単位の外、未帰属のどれか 1 つに振り分けます。単位の外のコメントと空行は直後のコードに属し、ファイル末尾のものは未帰属です。",
    "呼び出しのグラフ：TypeScript の型チェッカーで呼び出し先を決めます。呼び出し・new・JSX の要素と、引数や JSX の属性の値に書いた単位の名前を数えます。ルートの定義の element の JSX は、起点の決定にだけ使います。画面を ProtectedRoute などで包んでいれば、包む部品と中の画面の両方を起点にします。lazy(() => import(…)) で読む部品は、読み込む先の部品とみなします。",
    `実装へ広げる：呼び出し先が引数・変数・プロパティ・型やインターフェースのメンバー、abstract のメソッド、子のクラスに上書きのあるメソッドのときは、そこへ実際に流れ込む関数の値（代入・引数・JSX の属性・戻り値）と、子のクラスの実装を候補にし、それを含む単位へ辺を作ります（上限は${FLOW_LIMITS}）。除外したファイルの中の子のクラスは、候補にも外部にも数えません。`,
    "流れてきた関数の到達：共通の部品が渡された関数を呼ぶ辺は、その関数を渡した単位にも到達した機能だけがたどります（部品を使うほかの画面へは広がりません）。アプリの枠がコンテキストで配る関数のように、どの機能も到達しないところで渡された関数は、条件なしでたどります。",
    "単位でない関数：モジュールの直下のオブジェクトに書いた関数の行は単位の外に数えますが、呼ばれるものは中の呼び出しもたどります。どの機能のものかは、そのオブジェクトを使う単位への到達で決めます。要確認の呼び出し元では「(単位でない関数 行:列)」と表します。",
    "単位のないファイルの行：型・定数などの宣言は、その名前を書いた単位に到達した機能で等分します（別の宣言を通した使い方もたどります）。文言の辞書は 1 件ごとに、その鍵の文字列（`orders.title` など）を書いた単位に到達した機能で等分します。取り込みなどの残りの行は、ファイルの中の比率で分けます。起動の処理のように、機能の決まらないところも使う宣言は割り振りません。",
    `按分の方式：${mode}。${MODE_NOTES[mode]}、単位の外の行は、そのファイルの単位の行が各行き先に入った比率で、行の種類ごとに分けます。値は正確な分数で計算し、表示のときだけ小数第 2 位で四捨五入します。`,
    "基盤：基盤コード定義の規則に当たる単位の行は、どの機能が到達していても基盤の枠に入れます。ファイルの規則に当たるファイルは、すべての行を入れます。到達は変えないので、基盤のコードを通った先もたどります。",
    `外部の呼び出し（対象のファイルの外の宣言か、単位でないものの呼び出し）：${graph.externalCalls} 件（到達にも未解決にも使いません）`,
  ];

  if (csvGuarded) items.push("CSV の値：表計算ソフトで式として動かないように、`=`・`+`・`-`・`@` などで始まる文字列の先頭に `'` を付けました。");
  const [main] = followedConfigs;
  if (main) {
    items.push(
      `設定のファイル：tsconfig.json に対象のファイルがないので、references の先を読みました。コンパイラの設定は、対象のファイルが最も多い ${codeSpan(main.relativePath)} のものを使いました。設定ごとの対象のファイルの数（除外の前）は次のとおりです。`,
      [...followedConfigs.map((c) => `${codeSpan(c.relativePath)}：${c.targetCount} 件`), ...warnings.map((warning) => `警告：${visible(warning)}`)],
    );
  }
  if (globUses.length === 0) items.push("除外のパターン（定義の excludes と --exclude）：なし");
  else {
    items.push(
      "除外のパターン（定義の excludes、--exclude の順）：当たったファイルは計測・到達・按分・全体総量のどれにも入れず、型の解決にだけ使いました。",
      globUses.map(({ glob, matchedFiles }) => {
        const origin = glob.origin === "DEFINITION" ? "定義" : "--exclude";
        return `${codeSpan(glob.text)}（${origin}）：${matchedFiles} 件${matchedFiles === 0 ? `（警告：${unusedGlobWarning(glob)}）` : ""}`;
      }),
    );
  }
  out.list(items);
}
