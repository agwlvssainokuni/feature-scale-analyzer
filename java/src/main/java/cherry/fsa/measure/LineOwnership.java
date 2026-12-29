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

package cherry.fsa.measure;

import cherry.fsa.core.InternalException;
import cherry.fsa.core.LineClass;
import cherry.fsa.core.LineCounts;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 1 つのファイルの各行を、メソッド・メソッド外・未帰属のどれか 1 つに振り分けた結果。
 *
 * @param methods 渡した範囲の順の、メソッドごとの行
 */
record LineOwnership(List<LineCounts> methods, LineCounts outsideMethod, LineCounts unattributed) {

    /** 行の範囲（1 から、両端を含む）。 */
    record Span(int start, int end) {}

    private static final int OUTSIDE = -1;
    private static final int UNATTRIBUTED = -2;

    /** @param spans 開始位置の順に並べたメソッドの範囲 */
    static LineOwnership assign(LineProfile profile, List<Span> spans) {
        int lineCount = profile.lines().size();
        int[] owners = new int[lineCount];
        Arrays.fill(owners, OUTSIDE);
        for (int i = 0; i < spans.size(); i++) {
            Span span = spans.get(i);
            if (span.end() > lineCount) {
                throw new InternalException("method range " + span + " exceeds " + lineCount + " lines");
            }
            for (int line = span.start(); line <= span.end(); line++) {
                // 1 行に 2 つのメソッドがかかれば、先に始まる方の行とする
                if (owners[line - 1] == OUTSIDE) {
                    owners[line - 1] = i;
                }
            }
        }
        List<LineCounts.Counter> methods = new ArrayList<>();
        spans.forEach(span -> methods.add(new LineCounts.Counter()));
        LineCounts.Counter outside = new LineCounts.Counter();
        LineCounts.Counter unattributed = new LineCounts.Counter();
        // コメントと空行は直後のコードに属するので、後ろから決める
        int following = UNATTRIBUTED;
        for (int line = lineCount - 1; line >= 0; line--) {
            LineClass lineClass = profile.lines().get(line);
            if (owners[line] != OUTSIDE || lineClass == LineClass.CODE) {
                following = owners[line];
            }
            switch (following) {
                case UNATTRIBUTED -> unattributed.add(lineClass);
                case OUTSIDE -> outside.add(lineClass);
                default -> methods.get(following).add(lineClass);
            }
        }
        return new LineOwnership(
                methods.stream().map(LineCounts.Counter::toCounts).toList(),
                outside.toCounts(),
                unattributed.toCounts());
    }
}
