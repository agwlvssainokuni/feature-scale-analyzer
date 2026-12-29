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

package cherry.fsa.core;

/** 機能以外の行の行き先。 */
public enum Bucket {
    /** 基盤コード定義に当てはまった行。 */
    PLATFORM,
    /** どの機能も到達しない行。 */
    UNREACHED,
    /** どのメソッドにも型にも属さない行。 */
    UNATTRIBUTED,
    /** 構文解析できなかったファイルの行。 */
    UNPARSED
}
