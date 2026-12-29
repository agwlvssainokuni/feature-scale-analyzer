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
import path from "node:path";
import { API, flattenDiagnosticMessage } from "typescript/sync";
import type { Checker, CompilerOptions, Diagnostic, Program } from "typescript/sync";
import { createFileSystemLayer, serverFS } from "typescript/fs";
import { InputError, InternalError } from "../core/problems.ts";
import type { Problem } from "../core/problems.ts";

/** 読み取った設定（tsconfig.json など）。パスはすべて絶対パス。 */
export interface ParsedConfig {
  /** 設定が含むファイル。 */
  files: string[];
  /** 取り込みの名前の行き先（`paths` と `baseUrl`）。どちらもなければ空。 */
  paths: Map<string, string[]>;
  /** 参照先（`references`）の設定。 */
  references: string[];
  /** `paths` と `baseUrl` を除いた、コンパイラの設定。 */
  options: CompilerOptions;
}

export interface OpenedProgram {
  program: Program;
  checker: Checker;
}

/** 対象のファイルが 1 つもないという診断。誤りかどうかは、すべての設定を読んでから決める。 */
const NO_INPUTS = 18003;

/**
 * TypeScript のコンパイラ。別のプロセスで動くので、使い終わったら close で終わらせる。
 * 対象のプロジェクトは読むだけにする。どの設定でも、コンパイラからの書き込みと削除は内部エラーにする。
 */
export class Compiler {
  private readonly api: API;

  constructor() {
    const refuse = (): never => {
      throw new InternalError("コンパイラが対象のプロジェクトに書き込もうとしました");
    };
    this.api = new API({
      fs: {
        directoryExists: serverFS.useOS,
        fileExists: serverFS.useOS,
        getAccessibleEntries: serverFS.useOS,
        readFile: serverFS.useOS,
        realpath: serverFS.useOS,
        stat: serverFS.useOS,
        writeFile: refuse,
        removeFile: refuse,
      },
    });
  }

  close(): void {
    try {
      this.api.close();
    } catch {
      // 書き込みを拒んだ後は通信が切れていて、閉じられない。コンパイラのプロセスはもう終わっている。
    }
  }

  /** 設定を読む。誤りの文には、name（対象ルートからの相対パス）を出す。 */
  readConfig(file: string, name: string): ParsedConfig {
    const { config, error } = this.api.readConfigFile(file);
    if (error) throw new InputError([configProblem(error, name)]);
    const parsed = this.api.parseJsonConfigFileContent(config, { configFileName: file });
    const errors = parsed.errors.filter((d) => d.code !== NO_INPUTS);
    if (errors.length > 0) throw new InputError(errors.map((d) => configProblem(d, name)));

    // baseUrl と pathsBasePath は型に現れないが、設定に書いてあれば絶対パスで渡ってくる。
    const { baseUrl, paths, plugins, ...options } = parsed.options as CompilerOptions & { baseUrl?: string; pathsBasePath?: string; plugins?: unknown };
    const base = baseUrl ?? options.pathsBasePath ?? path.dirname(file);
    const targets = new Map(Object.entries(paths ?? {}).map(([pattern, to]) => [pattern, to.map((t) => path.resolve(base, t))]));
    // TypeScript 7 は baseUrl を使わない。前の版と同じ探し方になるように、「paths に当たらなければ baseUrl の下」を paths で書く。
    if (baseUrl !== undefined && !targets.has("*")) targets.set("*", [path.resolve(baseUrl, "*")]);
    return {
      files: parsed.fileNames.map((f) => path.resolve(f)),
      paths: targets,
      // 参照先がディレクトリなら、その直下の tsconfig.json を指す。
      references: (parsed.projectReferences ?? []).map((r) => (r.path.endsWith(".json") ? r.path : path.join(r.path, "tsconfig.json"))),
      options,
    };
  }

  /**
   * プログラムを組み立てる。texts のファイルは、ディスクの内容の代わりに渡した本文で読む
   * （文字の位置を、行を数えるのに使う本文とそろえるため）。
   */
  open(rootFiles: readonly string[], options: CompilerOptions, texts: ReadonlyMap<string, string>): OpenedProgram {
    const snapshot = this.api.createSnapshot({
      fileSystem: createFileSystemLayer([...texts]),
      createPrograms: [{ rootFiles, compilerOptions: { ...options, noEmit: true } }],
    });
    const program = snapshot.operation.createdPrograms[0];
    const project = snapshot.getProject(program.id);
    if (!project) throw new InternalError("コンパイラのプログラムを作れませんでした");
    return { program, checker: project.checker };
  }
}

function configProblem(d: Diagnostic, name: string): Problem {
  return {
    reason: `${name} を読めません：${flattenDiagnosticMessage(d, " ")}`,
    file: name,
    line: d.startPosition && d.startPosition.line + 1,
    fix: `${name} の書き方を直してください。`,
  };
}
