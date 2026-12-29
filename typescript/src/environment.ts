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

import type { allocate } from "./allocation/allocate.ts";

/** 外の世界との接点。テストで差し替える。 */
export interface Environment {
  stdout(text: string): void;
  stderr(text: string): void;
  /** 相対パスの基準。 */
  cwd: string;
  now(): Date;
  /** 実行 ID に使う 4 バイトの乱数。 */
  randomBytes(): Uint8Array;
  allocate: typeof allocate;
}
