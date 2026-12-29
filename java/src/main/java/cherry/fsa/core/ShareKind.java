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

/** 機能に入った行の内訳。 */
public enum ShareKind {
    /** 1 つの機能だけが到達したメソッドの行。 */
    DIRECT,
    /** 複数の機能で分けたか、メソッド外から受け取った行。 */
    ALLOCATED,
    /** 暗黙の紐づけで到達したメソッドの行と、メソッドのないファイルから受け取った行。 */
    IMPLICIT
}
