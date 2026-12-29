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

/** 行の種類ごとの行数。 */
public record LineCounts(int code, int comment, int blank) {

    public static final LineCounts ZERO = new LineCounts(0, 0, 0);

    public LineCounts {
        if (code < 0 || comment < 0 || blank < 0) {
            throw new InternalException("negative line count");
        }
    }

    public int get(LineClass lineClass) {
        return switch (lineClass) {
            case CODE -> code;
            case COMMENT -> comment;
            case BLANK -> blank;
        };
    }

    public LineCounts plus(LineCounts other) {
        return new LineCounts(
                Math.addExact(code, other.code),
                Math.addExact(comment, other.comment),
                Math.addExact(blank, other.blank));
    }

    public boolean isZero() {
        return code == 0 && comment == 0 && blank == 0;
    }

    /** 行を 1 つずつ数える。 */
    public static final class Counter {
        private final int[] counts = new int[LineClass.values().length];

        public void add(LineClass lineClass) {
            counts[lineClass.ordinal()]++;
        }

        public LineCounts toCounts() {
            return new LineCounts(counts[0], counts[1], counts[2]);
        }
    }
}
