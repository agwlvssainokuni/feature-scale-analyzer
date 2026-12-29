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

package cherry.fsa.data;

import cherry.fsa.core.MethodSignature;
import java.util.Comparator;

/**
 * 呼び出し先を決められなかった呼び出し。
 *
 * @param expression 式の文（表示用に加工済み）
 * @param detail 診断の文にだけ添える詳細。なければ null
 */
public record UnresolvedCall(
        String relativePath,
        int line,
        int column,
        MethodSignature caller,
        String expression,
        UnresolvedReason reason,
        String detail) {

    public static final Comparator<UnresolvedCall> ORDER = Comparator.comparing(UnresolvedCall::relativePath)
            .thenComparingInt(UnresolvedCall::line)
            .thenComparingInt(UnresolvedCall::column)
            .thenComparing(UnresolvedCall::caller);

    public String id() {
        return relativePath + ":" + line + ":" + column;
    }
}
