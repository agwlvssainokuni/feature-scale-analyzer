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

package cherry.fsa.input;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * エントリポイント定義のうち、Java の計測で使うもの。
 *
 * @param features 機能（ID の辞書順）
 * @param excludes 計測から外すファイルの glob（定義に書いた順）
 */
public record EntrypointDefinition(List<FeatureDefinition> features, List<String> excludes) {

    public EntrypointDefinition {
        features = features.stream()
                .sorted(Comparator.comparing(FeatureDefinition::featureId))
                .toList();
        excludes = List.copyOf(excludes);
    }

    /** 解析の結果を左右する中身の digest。書き方（YAML か JSON か、順番、コメント）が違っても、中身が同じなら同じ値になる。 */
    public String digest() {
        StringBuilder text = new StringBuilder();
        for (FeatureDefinition feature : features) {
            append(text, "feature", feature.featureId());
            append(text, "description", feature.description() == null ? "" : feature.description());
            feature.entrypoints().stream()
                    .map(Object::toString)
                    .distinct()
                    .sorted()
                    .forEach(method -> append(text, "method", method));
        }
        excludes.stream().distinct().sorted().forEach(glob -> append(text, "exclude", glob));
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 値の区切りがあいまいにならないよう、長さを付けてつなぐ。 */
    private static void append(StringBuilder text, String label, String value) {
        text.append(label).append(' ').append(value.length()).append(' ').append(value).append('\n');
    }
}
