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

/** 診断の種類。 */
public enum DiagnosticKind {
    /** ファイルを構文解析できなかった。 */
    PARSE_FAILED,
    /** UTF-8 として読めないバイトを置き換えた。 */
    ENCODING_INVALID,
    /** 呼び出し先を決められなかった。 */
    CALL_UNRESOLVED,
    /** 定義の起点に当てはまるメソッドがない。 */
    ENTRYPOINT_NOT_FOUND,
    /** 英語の文言がなく、日本語の文言を使った。 */
    MESSAGE_FALLBACK,
    /** 呼び出し回数の重みの合計が 0 なので、均等に分けた。 */
    EQUAL_SPLIT_FALLBACK,
    /** 記号リンクを辿らなかった。 */
    SYMLINK_SKIPPED,
    /** 型かメソッドのシグネチャが重なり、後のものを区別した。 */
    DUPLICATE_SIGNATURE,
    /** ビルド定義に書かれたモジュールがない。 */
    MODULE_NOT_FOUND,
    /** Gradle の settings に拾えない書き方があった。 */
    MODULE_DETECTION_INCOMPLETE,
    /** 対象ルートを 1 つのモジュールとして扱った。 */
    SINGLE_MODULE,
    /** Java のソースを含むディレクトリを既定の除外で外した。 */
    EXCLUDED_BY_DEFAULT,
    /** 依存 JAR のディレクトリに JAR がない。 */
    CLASSPATH_EMPTY_DIRECTORY,
    /** 依存 JAR か、その中のクラスを使わなかった。 */
    CLASSPATH_ENTRY_SKIPPED,
    /** 差し込み口が返した呼び出しを捨てた。 */
    CONTRIBUTION_IGNORED
}
