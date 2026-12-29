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
/**
 * ソースと yaml を、node で動く 1 つのファイル（fsa.mjs）にまとめる。
 * typescript は OS ごとの実行ファイルを使うので含めない。動かすときに node_modules から読む。
 *
 * 使い方：node scripts/build.ts [出力先]（既定は dist）
 */
import { buildSync } from "esbuild";
import fs from "node:fs";
import path from "node:path";

const root = path.dirname(import.meta.dirname);
const output = path.resolve(process.argv[2] ?? path.join(root, "dist"));

const comment = (text: string): string => `/*\n${text.trim().replace(/^/gm, " * ").replace(/ +$/gm, "")}\n */`;

const banner = [
  comment(`Copyright 2026 agwlvssainokuni\n\nLicensed under the Apache License, Version 2.0.\nhttp://www.apache.org/licenses/LICENSE-2.0`),
  // 含めたライブラリの条件に従い、著作権の表示を付ける。
  comment(`yaml (https://eemeli.org/yaml/)\n\n${fs.readFileSync(path.join(root, "node_modules/yaml/LICENSE"), "utf8")}`),
  // yaml の Node.js 用のコードは CommonJS で、require を使う。
  'import { createRequire } from "node:module";\nconst require = createRequire(import.meta.url);',
].join("\n");

buildSync({
  absWorkingDir: root,
  entryPoints: ["src/cli.ts"],
  outfile: path.join(output, "fsa.mjs"),
  bundle: true,
  external: ["typescript"],
  platform: "node",
  format: "esm",
  target: "node24",
  charset: "utf8",
  banner: { js: banner },
  logLevel: "warning",
});
fs.writeFileSync(path.join(output, "LICENSE"), fs.readFileSync(path.join(root, "../LICENSE")));
