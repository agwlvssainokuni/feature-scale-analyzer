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
 * このツールが使う Node.js の API の型。
 * 依存を増やさないため、`@types/node` は入れず、使うものだけをここに書く。
 */

declare module "node:fs" {
  interface Stats {
    readonly size: number;
    isDirectory(): boolean;
    isFile(): boolean;
  }
  interface WriteOptions {
    encoding?: "utf8";
    /** `wx` は、同じ名前のファイルがあれば失敗する。 */
    flag?: "w" | "wx";
  }
  export function chmodSync(path: string, mode: number): void;
  export function existsSync(path: string): boolean;
  export function mkdirSync(path: string, options?: { recursive?: boolean }): string | undefined;
  export function mkdtempSync(prefix: string): string;
  export function readdirSync(path: string): string[];
  export function readFileSync(path: string): Uint8Array;
  export function readFileSync(path: string, encoding: "utf8"): string;
  export function realpathSync(path: string): string;
  export function rmSync(path: string, options?: { recursive?: boolean; force?: boolean }): void;
  export function symlinkSync(target: string, path: string): void;
  export function statSync(path: string): Stats;
  export function writeFileSync(path: string, data: string | Uint8Array, options?: WriteOptions): void;
}

declare module "node:path" {
  export const sep: string;
  export function basename(path: string, suffix?: string): string;
  export function dirname(path: string): string;
  export function extname(path: string): string;
  export function isAbsolute(path: string): boolean;
  export function join(...paths: string[]): string;
  export function relative(from: string, to: string): string;
  export function resolve(...paths: string[]): string;
}

declare module "node:os" {
  export function tmpdir(): string;
}

declare module "node:crypto" {
  export function randomBytes(size: number): Uint8Array;
}

declare module "node:child_process" {
  interface SpawnResult {
    status: number | null;
    stdout: string;
    stderr: string;
  }
  export function spawnSync(command: string, args: readonly string[], options: { cwd?: string; encoding: "utf8" }): SpawnResult;
}

declare module "node:test" {
  interface TestContext {
    after(fn: () => void): void;
  }
  type TestBody = (t: TestContext) => void | Promise<void>;
  export function describe(name: string, body: () => void): void;
  export function test(name: string, body: TestBody): Promise<void>;
  export function after(fn: () => void): void;
  export function before(fn: () => void): void;
}

declare module "node:assert/strict" {
  interface Assert {
    (value: unknown, message?: string): asserts value;
    ok(value: unknown, message?: string): asserts value;
    equal<T>(actual: unknown, expected: T, message?: string): asserts actual is T;
    notEqual(actual: unknown, expected: unknown, message?: string): void;
    deepEqual<T>(actual: unknown, expected: T, message?: string): asserts actual is T;
    match(value: string, pattern: RegExp, message?: string): void;
    doesNotMatch(value: string, pattern: RegExp, message?: string): void;
    throws(fn: () => unknown, expected?: RegExp | ((error: unknown) => boolean), message?: string): void;
    fail(message?: string): never;
  }
  const assert: Assert;
  export default assert;
}

declare const process: {
  readonly argv: readonly string[];
  readonly execPath: string;
  exitCode: number | undefined;
  cwd(): string;
  readonly stdout: { write(text: string): boolean };
  readonly stderr: { write(text: string): boolean };
};

declare class TextDecoder {
  constructor(label?: string, options?: { fatal?: boolean; ignoreBOM?: boolean });
  decode(input: Uint8Array): string;
}

declare class TextEncoder {
  encode(input: string): Uint8Array;
}

interface ImportMeta {
  readonly dirname: string;
  readonly filename: string;
}
