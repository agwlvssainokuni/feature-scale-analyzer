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
import { InputError, InternalError, errorName } from "../core/problems.ts";

/** 実行 ID が重なったときに、乱数を変えて作り直す回数の上限。 */
const ATTEMPTS = 16;

/** 1 回の実行の結果を書くディレクトリ。 */
export interface RunDirectory {
  runId: string;
  path: string;
}

/** 開始時刻（UTC）を、秒までの ISO 8601 で表す（例：`2026-12-05T10:00:00Z`）。 */
export function formatTime(time: Date): string {
  return `${time.toISOString().slice(0, "yyyy-MM-ddTHH:mm:ss".length)}Z`;
}

/**
 * 出力先の下に `<開始時刻>-<乱数>` のディレクトリを新しく作る。既にあるディレクトリには書かない。
 * name は誤りの文に出す名前（利用者が書いたままのパス）。
 */
export function createRunDirectory(outputDir: string, name: string, startedAt: Date, randomBytes: () => Uint8Array): RunDirectory {
  const time = formatTime(startedAt).replaceAll(/[-:]/g, "");
  try {
    fs.mkdirSync(outputDir, { recursive: true });
    for (let i = 0; i < ATTEMPTS; i++) {
      const random = [...randomBytes()].map((byte) => byte.toString(16).padStart(2, "0")).join("");
      const directory = path.join(outputDir, `${time}-${random}`);
      if (createNew(directory)) return { runId: `${time}-${random}`, path: directory };
    }
  } catch (e) {
    throw new InputError([
      { reason: `出力先にディレクトリを作れません（${errorName(e)}）`, file: name, item: "--output-dir", fix: "書き込みのできるディレクトリを --output-dir に指定してください。" },
    ]);
  }
  throw new InternalError(`実行のディレクトリの名前が ${ATTEMPTS} 回続けて重なりました`);
}

/** ディレクトリを作る。既にあれば false。 */
function createNew(directory: string): boolean {
  try {
    fs.mkdirSync(directory);
    return true;
  } catch (e) {
    if (errorName(e) === "EEXIST") return false;
    throw e;
  }
}

/** 結果のファイルを新しく作る（UTF-8・BOM なし・LF）。 */
export function writeResult(directory: RunDirectory, name: string, content: string): void {
  const file = path.join(directory.path, name);
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, content, { encoding: "utf8", flag: "wx" });
}
