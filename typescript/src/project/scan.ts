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
import type { Compiler, ParsedConfig } from "../compiler/compiler.ts";
import type * as ts from "../compiler/ts.ts";
import { InputError } from "../core/problems.ts";
import type { Problem } from "../core/problems.ts";
import { compareText } from "../core/text.ts";
import { EXCLUDES_NAME } from "./glob.ts";
import type { Exclude, ExcludeUse } from "./glob.ts";

export interface ProjectFile {
  /** 対象ルートからの相対パス（`/` 区切り）。 */
  relativePath: string;
  absolutePath: string;
}

/** `references` の先にあった、対象のファイルを持つ設定。 */
export interface FollowedConfig {
  relativePath: string;
  /** この設定が含む対象のファイルの数（除外の前）。 */
  targetCount: number;
}

/** 対象のプロジェクトの、計測するファイルとコンパイラの設定。 */
export interface ProjectScan {
  /** 計測するファイル（相対パスの順）。 */
  targets: ProjectFile[];
  /** 除外の glob に当たったファイル（相対パスの順）。型の解決にだけ使う。 */
  excluded: ProjectFile[];
  /** コンパイラに渡すファイル。型の宣言のファイルや、除外したファイルも含む。 */
  programFiles: string[];
  options: ts.CompilerOptions;
  /** 除外の glob ごとの、当たったファイルの数（書いた順）。 */
  globUses: ExcludeUse[];
  /** `references` をたどったときに使った設定（対象の多い順）。先頭のものをコンパイラの設定にした。たどらなければ空。 */
  followedConfigs: FollowedConfig[];
  /** 設定を 1 つにまとめられなかったところの警告。 */
  warnings: string[];
}

interface Config extends ParsedConfig {
  relativePath: string;
  targets: ProjectFile[];
}

/** 計測の対象のファイルか。型の宣言・テスト・外部の依存を除く `.ts` と `.tsx`。 */
export function isTarget(relativePath: string): boolean {
  if (!/\.tsx?$/.test(relativePath) || /\.d\.ts$/.test(relativePath) || /\.(test|spec)\.tsx?$/.test(relativePath)) return false;
  return !relativePath.split("/").some((name) => name === "node_modules" || name === "__tests__");
}

/** 対象ルート直下の tsconfig.json から、計測するファイルを決める。 */
export function scanProject(compiler: Compiler, projectRoot: string, excludes: readonly Exclude[] = []): ProjectScan {
  const rootDir = findRoot(projectRoot);
  const reader = new ConfigReader(compiler, rootDir);
  const root = reader.read(path.join(rootDir, "tsconfig.json"));
  // Vite のひな形のように、tsconfig.json が references だけを持つ構成では、参照先の対象を合わせる。
  const referenced = root.targets.length > 0 ? [] : reader.readReferences(root);
  const configs = [root, ...referenced];

  const files = [...new Map(configs.flatMap((c) => c.targets).map((f) => [f.relativePath, f])).values()];
  files.sort((a, b) => compareText(a.relativePath, b.relativePath));
  if (files.length === 0) {
    throw new InputError([
      {
        reason: "計測の対象のファイルが 1 つもありません",
        file: root.relativePath,
        fix: "tsconfig.json の include・files・references が .ts・.tsx のファイル（.d.ts とテストを除く）を含むか、--project-root が正しいかを確かめてください。",
      },
    ]);
  }

  const isExcluded = (file: ProjectFile) => excludes.some((glob) => glob.matches(file.relativePath));
  const targets = files.filter((f) => !isExcluded(f));
  if (targets.length === 0) {
    throw new InputError([
      {
        reason: `すべての対象のファイル（${files.length} 件）が除外のパターンに当たり、計測するものがありません`,
        item: "excludes・--exclude",
        fix: `${EXCLUDES_NAME}を見直してください。`,
      },
    ]);
  }

  const followed = referenced.filter((c) => c.targets.length > 0).sort((a, b) => b.targets.length - a.targets.length);
  const [main = root, ...others] = followed;
  return {
    targets,
    excluded: files.filter(isExcluded),
    programFiles: [...new Set(configs.flatMap((c) => c.files))],
    ...combineOptions(main, others),
    globUses: excludes.map((glob) => ({ glob, matchedFiles: files.filter((f) => glob.matches(f.relativePath)).length })),
    followedConfigs: followed.map((c) => ({ relativePath: c.relativePath, targetCount: c.targets.length })),
  };
}

function findRoot(projectRoot: string): string {
  const fail = (reason: string, file: string): never => {
    throw new InputError([{ reason, file, item: "--project-root", fix: "tsconfig.json のあるディレクトリを --project-root に指定してください。" }]);
  };
  let rootDir: string | undefined;
  try {
    rootDir = fs.realpathSync(projectRoot);
  } catch {
    // ないものは、下でディレクトリでないものと合わせて誤りにする。
  }
  if (rootDir === undefined || !fs.statSync(rootDir).isDirectory()) return fail("対象ルートがないか、ディレクトリではありません", projectRoot);
  if (!fs.existsSync(path.join(rootDir, "tsconfig.json"))) return fail("対象ルートの直下に tsconfig.json がありません", "tsconfig.json");
  return rootDir;
}

class ConfigReader {
  private readonly compiler: Compiler;
  private readonly rootDir: string;

  constructor(compiler: Compiler, rootDir: string) {
    this.compiler = compiler;
    this.rootDir = rootDir;
  }

  private relative(file: string): string {
    return path.relative(this.rootDir, file).split(path.sep).join("/");
  }

  read(file: string): Config {
    const relativePath = this.relative(file);
    const parsed = this.compiler.readConfig(file, relativePath);
    const targets = parsed.files
      .map((absolutePath) => ({ relativePath: this.relative(absolutePath), absolutePath }))
      // 対象ルートの外のファイルは数えない（Windows の別のドライブでは絶対パスになる）。
      .filter((f) => !f.relativePath.startsWith("../") && !path.isAbsolute(f.relativePath) && isTarget(f.relativePath));
    return { ...parsed, relativePath, targets };
  }

  /** 参照先の設定を、入れ子も含めて書いた順に読む。互いに参照していても、1 つの設定は 1 度だけ読む。 */
  readReferences(root: Config): Config[] {
    const found: Config[] = [];
    const problems: Problem[] = [];
    const known = new Set([path.join(this.rootDir, root.relativePath)]);
    const follow = (from: Config): void => {
      for (const file of from.references) {
        if (known.has(file)) continue;
        known.add(file);
        if (!fs.existsSync(file)) {
          problems.push({
            reason: `${from.relativePath} の references の先の設定がありません`,
            file: this.relative(file),
            fix: `${from.relativePath} の references の path を直してください。`,
          });
          continue;
        }
        try {
          const config = this.read(file);
          found.push(config);
          follow(config);
        } catch (e) {
          if (!(e instanceof InputError)) throw e;
          problems.push(...e.problems);
        }
      }
    };
    follow(root);
    if (problems.length > 0) throw new InputError(problems);
    return found;
  }
}

/**
 * 1 つのプログラムのための、コンパイラの設定。main のものを使い、ほかの設定からは取り込みの名前の行き先（paths）だけを足す。
 * 同じ名前で行き先が違えば足せず、そのファイルの取り込みをたどれないことがあるので、警告にする。
 */
function combineOptions(main: Config, others: readonly Config[]): { options: ts.CompilerOptions; warnings: string[] } {
  const paths = new Map([...main.paths].map(([pattern, to]) => [pattern, { to, from: main }]));
  const warnings: string[] = [];
  for (const config of others) {
    for (const [pattern, to] of config.paths) {
      const used = paths.get(pattern);
      if (!used) paths.set(pattern, { to, from: config });
      else if (used.to.join("\n") !== to.join("\n")) {
        const [a, b] = [used.from.relativePath, config.relativePath];
        warnings.push(`paths の ${pattern} の行き先が ${a} と ${b} で違います（${a} のものを使うので、${b} のファイルの取り込みを正しくたどれないことがあります）`);
      }
    }
  }
  if (paths.size === 0) return { options: main.options, warnings };
  return { options: { ...main.options, paths: Object.fromEntries([...paths].map(([pattern, { to }]) => [pattern, to])) }, warnings };
}
