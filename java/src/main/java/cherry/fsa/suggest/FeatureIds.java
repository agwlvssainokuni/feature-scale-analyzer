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

package cherry.fsa.suggest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** 型とメソッドの名前から、仮の機能 ID を作る。 */
final class FeatureIds {

    private static final int MAX_LENGTH = 64;
    private static final Pattern WORD_BOUNDARY = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");

    private FeatureIds() {}

    /** 例：{@code OrderController} と {@code place} から {@code ORDER_CONTROLLER_PLACE}。 */
    static String base(String typeName, String methodName) {
        String words = separate(typeName) + "_" + separate(methodName);
        String id = words.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_|_$", "").toUpperCase(Locale.ROOT);
        return id.isEmpty() ? "FEATURE" : cut(id, MAX_LENGTH);
    }

    private static String separate(String name) {
        return WORD_BOUNDARY.matcher(name).replaceAll("_");
    }

    /** 同じ ID が続けば、2 つめから番号を付ける。番号を付けた ID は、ほかの候補の元の ID とも重ねない。 */
    static List<String> assign(List<String> bases) {
        Set<String> reserved = new HashSet<>(bases);
        Set<String> seen = new HashSet<>();
        List<String> ids = new ArrayList<>();
        for (String base : bases) {
            String id = base;
            if (!seen.add(base)) {
                int number = 2;
                do {
                    String suffix = "_" + number++;
                    id = cut(base, MAX_LENGTH - suffix.length()) + suffix;
                } while (!reserved.add(id));
            }
            ids.add(id);
        }
        return ids;
    }

    private static String cut(String id, int length) {
        return id.length() <= length ? id : id.substring(0, length).replaceAll("_+$", "");
    }
}
