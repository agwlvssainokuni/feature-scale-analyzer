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

/**
 * 処理を続けられる問題の記録。
 *
 * @param relativePath 対象ルートからの相対パス。なければ null
 * @param line 1 から数えた行。なければ null
 * @param message 英語の説明。入力から来た値は {@link DisplayText#quote} を通しておく
 */
public record Diagnostic(Severity severity, DiagnosticKind kind, String relativePath, Integer line, String message) {

    public static Diagnostic warning(DiagnosticKind kind, String relativePath, Integer line, String message) {
        return new Diagnostic(Severity.WARNING, kind, relativePath, line, message);
    }

    public static Diagnostic info(DiagnosticKind kind, String relativePath, Integer line, String message) {
        return new Diagnostic(Severity.INFO, kind, relativePath, line, message);
    }
}
