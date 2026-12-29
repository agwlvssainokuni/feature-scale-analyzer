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
import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.Glob;
import cherry.fsa.core.InputException;
import cherry.fsa.core.InputProblem;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.Settings.Origin;
import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** 引数と設定ファイルの値を確かめ、「引数 ＞ 設定ファイル」の順で決める。既定値は呼び出し側が入れる。 */
public final class SettingsResolver {

    private static final Pattern RULESET_VERSION = Pattern.compile("[A-Za-z0-9._-]{1,32}");
    private static final List<Key> PATH_KEYS =
            List.of(Key.PROJECT_ROOT, Key.ENTRYPOINTS, Key.PLATFORM, Key.OUTPUT_DIR);
    private static final List<Key> LIST_KEYS =
            List.of(Key.FORMAT, Key.MODULES, Key.EXCLUDE_MODULES, Key.EXCLUDE, Key.CLASSPATH);

    /** 引数に書かれた値。並びの項目も、書かれた順の文字列で持つ。 */
    public static final class Arguments {
        private final Map<Key, List<String>> values = new EnumMap<>(Key.class);
        private boolean includeTests;

        /** null なら書かれなかったものとする。 */
        public Arguments put(Key key, String value) {
            if (value != null) {
                values.put(key, List.of(value));
            }
            return this;
        }

        /** null なら書かれなかったものとする。 */
        public Arguments put(Key key, List<String> list) {
            if (list != null) {
                values.put(key, List.copyOf(list));
            }
            return this;
        }

        public Arguments includeTests(boolean flag) {
            includeTests = flag;
            return this;
        }
    }

    /** 1 つの項目に書かれた値と、その場所。 */
    private record Written(List<String> values, Origin origin, Integer line, String item, Path base) {}

    private final Path workingDirectory;
    private final Problems argumentProblems = new Problems(null);
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private Problems configProblems = new Problems(null);

    private SettingsResolver(Path workingDirectory) {
        this.workingDirectory = workingDirectory;
    }

    /** @param diagnostics 依存 JAR の展開で見つけた、続けられる問題 */
    public record Resolved(Settings settings, List<Diagnostic> diagnostics) {}

    /**
     * 設定を決める。
     *
     * @param required 引数か設定ファイルのどちらかで必ず決まる項目
     */
    public static Resolved resolve(Arguments arguments, List<Key> required, Path workingDirectory) {
        SettingsResolver resolver = new SettingsResolver(workingDirectory);
        return new Resolved(resolver.settings(arguments, required), List.copyOf(resolver.diagnostics));
    }

    private Settings settings(Arguments arguments, List<Key> required) {
        Settings settings = new Settings();
        Map<Key, Written> written = new EnumMap<>(Key.class);
        Path config = null;
        if (arguments.values.containsKey(Key.CONFIG)) {
            config = toPath(argument(arguments, Key.CONFIG), Key.CONFIG);
            settings.put(Key.CONFIG, config, Origin.ARGUMENT);
            if (config != null) {
                configProblems = new Problems(config);
                written.putAll(new ConfigFile(config).read());
            }
        }
        // 設定ファイルの形の誤りを、値の誤りより先に並べる
        List<InputProblem> shapeProblems = configProblems.sorted();
        if (config != null) {
            configProblems = new Problems(config);
        }
        for (Key key : Key.values()) {
            if (key == Key.CONFIG) {
                continue;
            }
            if (key == Key.INCLUDE_TESTS && arguments.includeTests) {
                settings.put(key, true, Origin.ARGUMENT);
                continue;
            }
            Written value = arguments.values.containsKey(key) ? argument(arguments, key) : written.get(key);
            if (value != null) {
                settings.put(key, convert(key, value), value.origin());
            } else if (required.contains(key)) {
                String label = key == Key.PROJECT_ROOT ? "<対象ルート>" : "<" + key.id() + ">";
                argumentProblems.add(
                        null,
                        key.option(),
                        "必須の値がありません。",
                        "引数に " + key.option() + " " + label + " を付けるか、設定ファイルに " + key.id() + ": " + label
                                + " を書いてください。");
            }
        }
        List<InputProblem> all = new ArrayList<>(shapeProblems);
        all.addAll(configProblems.sorted());
        all.addAll(argumentProblems.sorted());
        if (!all.isEmpty()) {
            throw new InputException(all);
        }
        return settings;
    }

    private Written argument(Arguments arguments, Key key) {
        return new Written(arguments.values.get(key), Origin.ARGUMENT, null, key.option(), workingDirectory);
    }

    private Object convert(Key key, Written value) {
        return switch (key) {
            case PROJECT_ROOT, ENTRYPOINTS, PLATFORM, CONFIG, OUTPUT_DIR -> toPath(value, key);
            case FORMAT -> formats(value);
            case ALLOCATION ->
                choice(value, AllocationMode.values(), Enum::name, "EQUAL_REACH か CALL_COUNT を指定してください。");
            case LANG -> choice(value, Language.values(), Language::id, "ja か en を指定してください。");
            case RULESET_VERSION -> rulesetVersion(value);
            case INCLUDE_TESTS -> Boolean.valueOf(value.values().getFirst());
            case MODULES, EXCLUDE_MODULES -> value.values();
            case EXCLUDE -> excludes(value);
            case CLASSPATH -> classpath(value);
        };
    }

    private Path toPath(Written value, Key key) {
        return toPath(value, value.values().getFirst(), key.id());
    }

    private Path toPath(Written written, String text, String label) {
        try {
            if (!text.isEmpty()) {
                return written.base().resolve(text).toAbsolutePath().normalize();
            }
        } catch (InvalidPathException e) {
            // 下でまとめて誤りにする
        }
        problem(written, label + " のパス「" + DisplayText.quote(text) + "」が正しくありません。", "正しいパスを指定してください。");
        return null;
    }

    private List<Format> formats(Written value) {
        String fix = "jsonl・json・csv・md の1つ以上を指定してください（引数はカンマ区切り、設定ファイルは並び）。";
        List<String> names = value.origin() == Origin.ARGUMENT
                ? Arrays.asList(value.values().getFirst().split(",", -1))
                : value.values();
        LinkedHashSet<Format> formats = new LinkedHashSet<>();
        for (String name : names) {
            Format format = find(Format.values(), Format::id, name.strip());
            if (format == null) {
                problem(value, "出力の形式「" + DisplayText.quote(name) + "」が正しくありません。", fix);
            } else {
                formats.add(format);
            }
        }
        if (names.isEmpty()) {
            problem(value, "出力の形式が空です。", fix);
        }
        return List.copyOf(formats);
    }

    private <E> E choice(Written value, E[] choices, Function<E, String> name, String fix) {
        String text = value.values().getFirst();
        E found = find(choices, name, text);
        if (found == null) {
            problem(value, "値「" + DisplayText.quote(text) + "」が正しくありません。", fix);
        }
        return found;
    }

    private static <E> E find(E[] choices, Function<E, String> name, String text) {
        return Arrays.stream(choices)
                .filter(choice -> name.apply(choice).equals(text))
                .findFirst()
                .orElse(null);
    }

    private String rulesetVersion(Written value) {
        String text = value.values().getFirst();
        if (!RULESET_VERSION.matcher(text).matches()) {
            problem(value, "ルールのバージョン「" + DisplayText.quote(text) + "」が正しくありません。", "英数字・.・-・_ の1〜32文字で指定してください（例：1.0）。");
        }
        return text;
    }

    private List<String> excludes(Written value) {
        for (String glob : value.values()) {
            String reason = Glob.check(glob);
            if (reason != null) {
                problem(value, reason, Glob.FIX);
            }
        }
        return value.values();
    }

    private List<Path> classpath(Written value) {
        List<Path> paths = new ArrayList<>();
        for (String text : value.values()) {
            if (value.origin() == Origin.ARGUMENT) {
                for (String part : text.split(Pattern.quote(File.pathSeparator))) {
                    if (!part.isEmpty()) {
                        paths.add(toPath(value, part, "classpath"));
                    }
                }
            } else {
                paths.add(toPath(value, text, "classpath"));
            }
        }
        paths.removeIf(java.util.Objects::isNull);
        return ClasspathExpander.expand(paths, diagnostics, (reason, fix) -> problem(value, reason, fix));
    }

    private void problem(Written value, String reason, String fix) {
        Problems target = value.origin() == Origin.CONFIG ? configProblems : argumentProblems;
        target.add(value.line(), value.item(), reason, fix);
    }

    /** 設定ファイルの読み取り。 */
    private final class ConfigFile {
        private final Path file;

        ConfigFile(Path file) {
            this.file = file;
        }

        Map<Key, Written> read() {
            Map<Key, Written> written = new EnumMap<>(Key.class);
            if (!InputText.hasExtension(file, ".yaml", ".yml", ".json")) {
                configProblems.add(
                        null,
                        null,
                        "設定ファイルとして読めない拡張子です。",
                        "設定ファイルは YAML（.yaml・.yml）か JSON（.json）で書き、その拡張子を付けてください。");
                return written;
            }
            DocNode root = DocumentParser.read(file, configProblems);
            if (root == null) {
                return written;
            }
            List<String> keys = new ArrayList<>(List.of("schemaVersion"));
            Arrays.stream(Key.values()).filter(k -> k != Key.CONFIG).map(Key::id).forEach(keys::add);
            MapReader map = MapReader.of(root, "", keys, configProblems);
            if (map == null) {
                return written;
            }
            map.checkSchemaVersion();
            for (Key key : Key.values()) {
                DocNode node = key == Key.CONFIG ? null : map.get(key.id());
                if (node != null && !node.is(DocNode.Type.NULL) && !node.is(DocNode.Type.BROKEN)) {
                    List<String> values = values(map, key, node);
                    if (values != null) {
                        Path base = file.toAbsolutePath().getParent();
                        written.put(key, new Written(values, Origin.CONFIG, node.line(), key.id(), base));
                    }
                }
            }
            return written;
        }

        private List<String> values(MapReader map, Key key, DocNode node) {
            String id = key.id();
            if (LIST_KEYS.contains(key)) {
                if (node.is(DocNode.Type.LIST)
                        && node.items().stream().allMatch(item -> item.is(DocNode.Type.STRING))) {
                    return node.items().stream().map(DocNode::text).toList();
                }
                map.problem(id, "文字列の並びではありません。", id + " には文字列の並びを書いてください（例：" + id + ": [a, b]）。");
                return null;
            }
            boolean ok =
                    switch (key) {
                        case INCLUDE_TESTS -> node.is(DocNode.Type.BOOLEAN);
                        case RULESET_VERSION -> node.is(DocNode.Type.STRING) || node.is(DocNode.Type.NUMBER);
                        default -> node.is(DocNode.Type.STRING);
                    };
            if (!ok) {
                String expected = key == Key.INCLUDE_TESTS ? "true か false" : "文字列";
                map.problem(id, expected + "ではありません。", id + " には " + expected + " を書いてください。");
                return null;
            }
            return List.of(PATH_KEYS.contains(key) ? node.text() : node.text().strip());
        }
    }
}
