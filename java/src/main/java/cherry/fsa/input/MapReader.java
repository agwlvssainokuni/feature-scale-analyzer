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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 木の対応表から決まった項目だけを読み、形の違いを誤りとして集める。読めなかった値は null で返す。 */
final class MapReader {

    static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    static final String ID_FIX = "英数字・_・- の 1〜64 文字で書いてください（数だけのときは引用符で囲んでください）。";

    private static final Pattern SCHEMA_VERSION = Pattern.compile("1(\\.[0-9]+)*");

    private final DocNode node;
    private final String path;
    private final Problems problems;

    private MapReader(DocNode node, String path, Problems problems) {
        this.node = node;
        this.path = path;
        this.problems = problems;
    }

    /** 対応表でなければ、誤りを記録して null を返す。知らないキーもここで確かめる。 */
    static MapReader of(DocNode node, String path, List<String> allowedKeys, Problems problems) {
        if (!node.is(DocNode.Type.MAP)) {
            if (!node.is(DocNode.Type.BROKEN)) {
                String keys = String.join("・", allowedKeys);
                problems.add(node.line(), nullIfEmpty(path), "対応表ではありません。", "キーと値で書いてください（書けるキー：" + keys + "）。");
            }
            return null;
        }
        MapReader reader = new MapReader(node, path, problems);
        node.entries().forEach((key, value) -> {
            if (!allowedKeys.contains(key)) {
                problems.add(
                        value.line(),
                        reader.itemPath(DisplayText.quote(key)),
                        "知らない項目です。",
                        unknownKeyFix(key, allowedKeys));
            }
        });
        return reader;
    }

    private static String unknownKeyFix(String key, List<String> allowedKeys) {
        if (allowedKeys.contains("entrypoints") && allowedKeys.contains("featureId")) {
            if (key.equals("routes")) {
                return "画面のルートは、entrypoints に「- route: /orders」の形で書いてください。";
            }
            if (key.equals("units")) {
                return "TypeScript の関数は、entrypoints に「- unit: src/export.ts#exportCsv」の形で書いてください。";
            }
        }
        return "書けるキーは " + String.join("・", allowedKeys) + " です。";
    }

    int line() {
        return node.line();
    }

    boolean has(String key) {
        return node.entries().containsKey(key);
    }

    DocNode get(String key) {
        return node.entries().get(key);
    }

    /** 必須の項目があるか。なければ誤りを記録する。 */
    boolean require(String key, String fix) {
        if (has(key)) {
            return true;
        }
        problems.add(node.line(), itemPath(key), "必須の項目がありません。", fix);
        return false;
    }

    String string(String key, String fix) {
        DocNode value = get(key);
        if (value == null || value.is(DocNode.Type.BROKEN)) {
            return null;
        }
        if (!value.is(DocNode.Type.STRING)) {
            problems.add(value.line(), itemPath(key), "文字列ではありません。", fix);
            return null;
        }
        return value.text();
    }

    /** 文字列か null を書ける項目。 */
    String optionalString(String key, String fix) {
        DocNode value = get(key);
        return value == null || value.is(DocNode.Type.NULL) ? null : string(key, fix);
    }

    /** 並びの要素。並びでなければ誤りを記録して空を返す。 */
    List<DocNode> list(String key, String fix) {
        DocNode value = get(key);
        if (value == null || value.is(DocNode.Type.BROKEN)) {
            return List.of();
        }
        if (!value.is(DocNode.Type.LIST)) {
            problems.add(value.line(), itemPath(key), "並びではありません。", fix);
            return List.of();
        }
        return value.items();
    }

    /** 空でない文字列の並び。重なりも誤りにする。 */
    List<Located> uniqueStrings(String key, String fix) {
        List<Located> values = new ArrayList<>();
        List<DocNode> items = list(key, fix);
        for (int i = 0; i < items.size(); i++) {
            DocNode item = items.get(i);
            String itemPath = itemPath(key) + "[" + i + "]";
            if (item.is(DocNode.Type.BROKEN)) {
                continue;
            }
            if (!item.is(DocNode.Type.STRING) || item.text().isEmpty()) {
                problems.add(item.line(), itemPath, "空でない文字列ではありません。", fix);
            } else if (values.stream().anyMatch(v -> v.text().equals(item.text()))) {
                problems.add(item.line(), itemPath, "同じ値が重なっています。", "同じ値は 1 度だけ書いてください。");
            } else {
                values.add(new Located(item.text(), item.line(), itemPath));
            }
        }
        return values;
    }

    /** 位置つきの文字列。 */
    record Located(String text, int line, String item) {}

    void checkSchemaVersion() {
        DocNode version = get("schemaVersion");
        if (version == null || version.is(DocNode.Type.BROKEN)) {
            return;
        }
        boolean readable = version.is(DocNode.Type.STRING) || version.is(DocNode.Type.NUMBER);
        if (!readable || !SCHEMA_VERSION.matcher(version.text()).matches()) {
            problems.add(
                    version.line(),
                    itemPath("schemaVersion"),
                    "このツールが読めない形式の版です。",
                    "schemaVersion を \"1.0\" にするか、省いてください。");
        }
    }

    String itemPath(String key) {
        return path.isEmpty() ? key : path + "." + key;
    }

    void problem(String key, String reason, String fix) {
        DocNode value = get(key);
        problems.add(value == null ? node.line() : value.line(), itemPath(key), reason, fix);
    }

    private static String nullIfEmpty(String text) {
        return text.isEmpty() ? null : text;
    }
}
