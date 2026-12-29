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
 * TypeScript のコンパイラのうち、このツールが使うもの。ほかの部品はここから `ts` として取り込む。
 * 構文木（`typescript/ast`）はこちらのプロセスで読める。型と記号（`typescript/sync`）は、別のプロセスで動くコンパイラに尋ねる。
 */
export * from "typescript/ast";
export { SymbolFlags, TypeFlags, isUnionType } from "typescript/sync";
export type { Checker, CompilerOptions, Program, Symbol, Type } from "typescript/sync";
