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
 * 呼び出し箇所。1 つの式に呼び出し元や呼び出し先が複数あれば、組ごとに 1 件になる。
 *
 * @param dispatchTargetCount 同じ式の呼び出し先の数
 */
public record CallSite(
        String relativePath,
        int line,
        int column,
        MethodSignature caller,
        MethodSignature callee,
        int dispatchTargetCount) {

    public static final Comparator<CallSite> ORDER = Comparator.comparing(CallSite::relativePath)
            .thenComparingInt(CallSite::line)
            .thenComparingInt(CallSite::column)
            .thenComparing(CallSite::callee)
            .thenComparing(CallSite::caller);

    public String id() {
        return relativePath + ":" + line + ":" + column;
    }
}
