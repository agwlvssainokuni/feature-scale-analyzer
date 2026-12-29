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

package cherry.fsa.graph;

/** 呼び出し先を決められなかった理由。 */
public enum UnresolvedReason {
    /** 受け手か引数の型が、ソースにも JDK にも依存 JAR にもない。 */
    NOT_IN_SOURCE,
    /** 候補を 1 つに決められない。 */
    AMBIGUOUS,
    /** 受け手の型が分からない。 */
    RECEIVER_UNKNOWN,
    /** 本体のある呼び出し先が、ソースに 1 つもない。 */
    NO_IMPLEMENTATION,
    /** リフレクションなど、実行時に決まる呼び出し。 */
    DYNAMIC,
    /** 型の解決の部品が失敗した。 */
    RESOLVER_ERROR
}
