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

/** 按分の明細が表す行の範囲。 */
public enum LineScope {
    /** メソッドの中。 */
    IN_METHOD,
    /** メソッドの外。 */
    OUTSIDE_METHOD,
    /** 未帰属。 */
    UNATTRIBUTED,
    /** ファイルの全体。 */
    WHOLE_FILE
}
