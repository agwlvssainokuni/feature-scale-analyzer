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

import cherry.fsa.core.AllocationMode;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 決まった設定。値ごとに、どこから来たかを覚えている。 */
public final class Settings {

    /** 設定の項目。宣言の順は、レポートの「使った設定」の順。 */
    public enum Key {
        PROJECT_ROOT("projectRoot", "--project-root"),
        ENTRYPOINTS("entrypoints", "--entrypoints"),
        PLATFORM("platform", "--platform"),
        CONFIG("config", "--config"),
        OUTPUT_DIR("outputDir", "--output-dir"),
        FORMAT("format", "--format"),
        ALLOCATION("allocation", "--allocation"),
        RULESET_VERSION("rulesetVersion", "--ruleset-version"),
        LANG("lang", "--lang"),
        INCLUDE_TESTS("includeTests", "--include-tests"),
        MODULES("modules", "--module"),
        EXCLUDE_MODULES("excludeModules", "--exclude-module"),
        EXCLUDE("exclude", "--exclude"),
        CLASSPATH("classpath", "--classpath");

        private final String id;
        private final String option;

        Key(String id, String option) {
            this.id = id;
            this.option = option;
        }

        /** 設定ファイルと {@code run.json} でのキー。 */
        public String id() {
            return id;
        }

        /** 引数の名前。 */
        public String option() {
            return option;
        }
    }

    /** 値の出どころ。 */
    public enum Origin {
        ARGUMENT("argument"),
        CONFIG("config"),
        DEFAULT("default"),
        SOURCE_RUN("sourceRun");

        private final String id;

        Origin(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    private final Map<Key, Object> values = new EnumMap<>(Key.class);
    private final Map<Key, Origin> origins = new EnumMap<>(Key.class);

    /** 値を決める。null の値は決まっていないものとして何もしない。 */
    public Settings put(Key key, Object value, Origin origin) {
        if (value != null) {
            values.put(key, value);
            origins.put(key, origin);
        }
        return this;
    }

    public boolean has(Key key) {
        return values.containsKey(key);
    }

    /** まだ決まっていない項目に既定値を入れる。 */
    public Settings withDefaults(Path workingDirectory) {
        putDefault(Key.OUTPUT_DIR, workingDirectory.resolve("fsa-out").toAbsolutePath().normalize());
        putDefault(Key.FORMAT, List.of(Format.JSONL, Format.CSV, Format.MD));
        putDefault(Key.ALLOCATION, AllocationMode.EQUAL_REACH);
        putDefault(Key.RULESET_VERSION, "1.0");
        putDefault(Key.LANG, Language.JA);
        putDefault(Key.INCLUDE_TESTS, false);
        for (Key list : List.of(Key.MODULES, Key.EXCLUDE_MODULES, Key.EXCLUDE, Key.CLASSPATH)) {
            putDefault(list, List.of());
        }
        return this;
    }

    /** {@code report} の設定。やり直せる項目で決まっていないものと、解析で決まった項目に、元の実行の値を使う。 */
    public Settings inherit(Settings source, Path defaultOutputDirectory) {
        for (Key key : Key.values()) {
            boolean fixed =
                    switch (key) {
                        case PROJECT_ROOT, INCLUDE_TESTS, MODULES, EXCLUDE_MODULES, EXCLUDE, CLASSPATH -> true;
                        default -> false;
                    };
            if (key != Key.CONFIG && (fixed || !has(key))) {
                Object value = key == Key.OUTPUT_DIR ? defaultOutputDirectory : source.values.get(key);
                values.remove(key);
                put(key, value, Origin.SOURCE_RUN);
                origins.put(key, Origin.SOURCE_RUN);
            }
        }
        return this;
    }

    private void putDefault(Key key, Object value) {
        if (!has(key)) {
            put(key, value, Origin.DEFAULT);
        }
    }

    public Origin origin(Key key) {
        return origins.getOrDefault(key, Origin.DEFAULT);
    }

    /** 決まっていなければ null。 */
    public Path path(Key key) {
        return (Path) values.get(key);
    }

    @SuppressWarnings("unchecked")
    public List<String> strings(Key key) {
        return (List<String>) values.getOrDefault(key, List.of());
    }

    @SuppressWarnings("unchecked")
    public List<Path> classpath() {
        return (List<Path>) values.getOrDefault(Key.CLASSPATH, List.of());
    }

    @SuppressWarnings("unchecked")
    public List<Format> formats() {
        return (List<Format>) values.getOrDefault(Key.FORMAT, List.of());
    }

    public AllocationMode allocation() {
        return (AllocationMode) values.get(Key.ALLOCATION);
    }

    public String rulesetVersion() {
        return (String) values.get(Key.RULESET_VERSION);
    }

    public Language language() {
        return (Language) values.getOrDefault(Key.LANG, Language.JA);
    }

    public boolean includeTests() {
        return (Boolean) values.getOrDefault(Key.INCLUDE_TESTS, false);
    }

    /** 記録と表示に使う形。文字列・真偽値・文字列の並びのどれか。決まっていなければ null。 */
    public Object plainValue(Key key) {
        Object value = values.get(key);
        return switch (value) {
            case null -> null;
            case Boolean b -> b;
            case List<?> list -> list.stream().map(Settings::plainText).toList();
            default -> plainText(value);
        };
    }

    private static String plainText(Object value) {
        return switch (value) {
            case Format format -> format.id();
            case Language language -> language.id();
            default -> value.toString();
        };
    }
}
