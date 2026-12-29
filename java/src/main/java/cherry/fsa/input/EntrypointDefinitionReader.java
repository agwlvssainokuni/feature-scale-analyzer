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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.Glob;
import cherry.fsa.core.MethodSelector;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** エントリポイント定義（YAML・JSON）を読む。形式は TypeScript 版と共通で、ほかの言語の起点は形だけ見て読み飛ばす。 */
public final class EntrypointDefinitionReader {

    private static final List<String> ROOT_KEYS = List.of("schemaVersion", "features", "ignoredRoutes", "excludes");
    private static final List<String> FEATURE_KEYS = List.of("featureId", "description", "entrypoints");
    private static final List<String> ENTRYPOINT_KEYS = List.of("method", "route", "unit");
    private static final String ENTRYPOINTS_FIX =
            "起点を 1 つ以上、並びで書いてください（例：entrypoints: に続けて - method: cherry.app.order.OrderController#place）。";

    private final Problems problems;

    private EntrypointDefinitionReader(Problems problems) {
        this.problems = problems;
    }

    /** 読めなければ誤りを記録して null を返す。 */
    public static EntrypointDefinition read(Path file, Problems problems) {
        if (!InputText.hasExtension(file, ".yaml", ".yml", ".json")) {
            problems.add(
                    null,
                    null,
                    "エントリポイント定義として読めない拡張子です。",
                    "エントリポイント定義は YAML（.yaml・.yml）か JSON（.json）で書き、その拡張子を付けてください。");
            return null;
        }
        DocNode root = DocumentParser.read(file, problems);
        if (root == null) {
            if (problems.isEmpty()) {
                problems.add(null, null, "中身がありません。", "features に機能を 1 つ以上書いてください。");
            }
            return null;
        }
        EntrypointDefinition definition = new EntrypointDefinitionReader(problems).definition(root);
        return problems.isEmpty() ? definition : null;
    }

    private EntrypointDefinition definition(DocNode root) {
        MapReader map = MapReader.of(root, "", ROOT_KEYS, problems);
        if (map == null) {
            return null;
        }
        map.checkSchemaVersion();
        List<FeatureDefinition> features = features(map);
        map.uniqueStrings("ignoredRoutes", "ルートのパスを文字列の並びで書いてください（例：ignoredRoutes: [\"*\"]）。");
        List<String> excludes = excludes(map);
        if (problems.isEmpty() && features.stream().allMatch(f -> f.entrypoints().isEmpty())) {
            map.problem(
                    "features",
                    "Java の起点（method）が 1 つもありません。",
                    "Java 用の定義か確かめ、entrypoints に - method: <型の FQCN>#<メソッド名> を書いてください。");
        }
        return new EntrypointDefinition(features, excludes);
    }

    private List<String> excludes(MapReader map) {
        List<String> excludes = new ArrayList<>();
        for (MapReader.Located glob : map.uniqueStrings("excludes", "glob を文字列の並びで書いてください（例：excludes: [\"**/generated/**\"]）。")) {
            String reason = Glob.check(glob.text());
            if (reason != null) {
                problems.add(glob.line(), glob.item(), reason, Glob.FIX);
            }
            excludes.add(glob.text());
        }
        return excludes;
    }

    private List<FeatureDefinition> features(MapReader map) {
        String fix = "機能を 1 つ以上、並びで書いてください（例：features: に続けて - featureId: ORDER）。";
        if (!map.require("features", fix)) {
            return List.of();
        }
        List<DocNode> items = map.list("features", fix);
        if (items.isEmpty() && map.get("features").is(DocNode.Type.LIST)) {
            map.problem("features", "機能が 1 つもありません。", fix);
        }
        List<FeatureDefinition> features = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            MapReader feature = MapReader.of(items.get(i), "features[" + i + "]", FEATURE_KEYS, problems);
            if (feature != null) {
                String id = featureId(feature, ids);
                String description = feature.optionalString("description", "説明を文字列で書いてください。");
                features.add(new FeatureDefinition(id == null ? "" : id, description, entrypoints(feature)));
            }
        }
        return features;
    }

    private String featureId(MapReader feature, Set<String> ids) {
        if (!feature.require("featureId", MapReader.ID_FIX)) {
            return null;
        }
        String id = feature.string("featureId", MapReader.ID_FIX);
        if (id != null && !MapReader.ID.matcher(id).matches()) {
            feature.problem("featureId", "機能 ID「" + DisplayText.quote(id) + "」の形が正しくありません。", MapReader.ID_FIX);
        } else if (id != null && !ids.add(id)) {
            feature.problem("featureId", "機能 ID「" + id + "」が重なっています。", "機能 ID はファイルの中で一意にしてください。");
        }
        return id;
    }

    private List<MethodSelector> entrypoints(MapReader feature) {
        if (!feature.require("entrypoints", ENTRYPOINTS_FIX)) {
            return List.of();
        }
        List<DocNode> items = feature.list("entrypoints", ENTRYPOINTS_FIX);
        if (items.isEmpty() && feature.get("entrypoints").is(DocNode.Type.LIST)) {
            feature.problem("entrypoints", "起点が 1 つもありません。", ENTRYPOINTS_FIX);
        }
        Set<MethodSelector> selectors = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            String path = feature.itemPath("entrypoints") + "[" + i + "]";
            MapReader entry = MapReader.of(items.get(i), path, ENTRYPOINT_KEYS, problems);
            if (entry != null) {
                entrypoint(entry, items.get(i), path, seen, selectors);
            }
        }
        return List.copyOf(selectors);
    }

    private void entrypoint(
            MapReader entry, DocNode node, String path, Set<String> seen, Set<MethodSelector> selectors) {
        List<String> keys = ENTRYPOINT_KEYS.stream().filter(entry::has).toList();
        if (keys.size() != 1) {
            // 知らないキーだけのときは、その誤りを記録済み
            if (!keys.isEmpty() || node.entries().isEmpty()) {
                problems.add(
                        node.line(),
                        path,
                        "method・route・unit のちょうど 1 つが書かれていません。",
                        "1 つの起点には method・route・unit のどれか 1 つだけを書いてください。");
            }
            return;
        }
        String key = keys.getFirst();
        String fix = "起点を文字列で書いてください（例：- method: cherry.app.order.OrderController#place）。";
        String value = entry.string(key, fix);
        if (value == null) {
            return;
        }
        if (value.isBlank()) {
            entry.problem(key, "起点が空です。", fix);
            return;
        }
        String identity = value;
        if (key.equals("method")) {
            try {
                MethodSelector selector = MethodSelector.parse(value);
                identity = selector.toString();
                selectors.add(selector);
            } catch (MethodSelector.FormatException e) {
                entry.problem(key, e.getMessage(), e.fix());
                return;
            }
        }
        if (!seen.add(key + " " + identity)) {
            entry.problem(key, "同じ機能の中で起点が重なっています。", "同じ起点は 1 度だけ書いてください。");
        }
    }
}
