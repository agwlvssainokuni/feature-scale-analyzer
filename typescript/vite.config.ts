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
import { defineConfig } from "vite";

const root = import.meta.dirname;
const PROGRAM = "fsa.mjs";

const comment = (text: string): string => `/*\n${text.trim().replace(/^/gm, " * ").replace(/ +$/gm, "")}\n */`;

const banner = [
  comment(`Copyright 2026 agwlvssainokuni\n\nLicensed under the Apache License, Version 2.0.\nhttp://www.apache.org/licenses/LICENSE-2.0`),
  // 含めたライブラリの条件に従い、著作権の表示を付ける。
  comment(`yaml (https://eemeli.org/yaml/)\n\n${fs.readFileSync(path.join(root, "node_modules/yaml/LICENSE"), "utf8")}`),
].join("\n");

/**
 * ソースと yaml を、node で動く 1 つのファイル（dist/fsa.mjs）にまとめる。
 * typescript は OS ごとの実行ファイルを使うので含めない。動かすときに node_modules から読む。
 */
export default defineConfig({
  root,
  plugins: [
    {
      name: "license-and-mode",
      generateBundle() {
        this.emitFile({ type: "asset", fileName: "LICENSE", source: fs.readFileSync(path.join(root, "../LICENSE")) });
      },
      // 1 行目の #! で、直に起動できるようにする。
      writeBundle({ dir }) {
        fs.chmodSync(path.join(dir!, PROGRAM), 0o755);
      },
    },
  ],
  ssr: { external: ["typescript"], noExternal: true },
  build: {
    ssr: "src/cli.ts",
    target: "node24",
    rolldownOptions: { output: { entryFileNames: PROGRAM, banner } },
  },
});
