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
import { test } from "node:test";
import assert from "node:assert/strict";
import { Glob, globProblem } from "../src/project/glob.ts";

const matches = (glob: string, path: string) => new Glob(glob).matches(path);

test("glob は相対パスの全体に当てる", () => {
  const cases: [glob: string, hit: string[], miss: string[]][] = [
    ["vite.config.ts", ["vite.config.ts"], ["src/vite.config.ts", "viteXconfig.ts", "Vite.config.ts"]],
    ["src/*.ts", ["src/a.ts", "src/.ts"], ["src/a/b.ts", "src/a.tsx"]],
    ["src/?.ts", ["src/a.ts", "src/あ.ts"], ["src/ab.ts", "src/.ts"]],
    ["e2e/**", ["e2e/a.ts", "e2e/a/b.ts", "e2e"], ["src/e2e/a.ts", "e2e2/a.ts"]],
    ["**/generated/**", ["generated/a.ts", "a/b/generated/c/d.ts"], ["a/generated2/b.ts"]],
    ["src/**/testing/*.ts", ["src/testing/a.ts", "src/a/b/testing/c.ts"], ["src/testing/a/b.ts", "testing/a.ts"]],
    ["**", ["a.ts", "a/b.ts"], []],
    ["src/$a(b)+.ts", ["src/$a(b)+.ts"], ["src/$abb.ts"]],
  ];
  for (const [glob, hit, miss] of cases) {
    for (const path of hit) assert.ok(matches(glob, path), `${glob} は ${path} に当たる`);
    for (const path of miss) assert.ok(!matches(glob, path), `${glob} は ${path} に当たらない`);
  }
});

test("** をいくつ並べても、すぐに終わる", () => {
  assert.ok(!matches(`${"**/a/".repeat(40)}x`, "a/".repeat(60) + "b"));
});

test("使えない書き方は誤り", () => {
  for (const glob of ["", "a[bc].ts", "{a,b}.ts", "a\\b.ts", "/src/a.ts", "src//a.ts", "src/", "./a.ts", "src/../a.ts", "src/**.ts", "a**/b.ts"]) {
    assert.ok(globProblem(glob, "パターン") !== undefined, `${glob} は誤り`);
  }
  for (const glob of ["**", "a.ts", "src/**/*.ts", "a*b?.ts", "..a/b.ts"]) assert.equal(globProblem(glob, "パターン"), undefined);
});
