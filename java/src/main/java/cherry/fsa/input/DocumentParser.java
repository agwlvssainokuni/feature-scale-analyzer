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
import cherry.fsa.core.InputException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.lowlevel.Parse;
import org.snakeyaml.engine.v2.events.AliasEvent;
import org.snakeyaml.engine.v2.events.CollectionStartEvent;
import org.snakeyaml.engine.v2.events.DocumentStartEvent;
import org.snakeyaml.engine.v2.events.Event;
import org.snakeyaml.engine.v2.events.MappingEndEvent;
import org.snakeyaml.engine.v2.events.MappingStartEvent;
import org.snakeyaml.engine.v2.events.NodeEvent;
import org.snakeyaml.engine.v2.events.ScalarEvent;
import org.snakeyaml.engine.v2.events.SequenceEndEvent;
import org.snakeyaml.engine.v2.events.StreamEndEvent;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;

/**
 * YAML と JSON を、位置つきの木に読む。
 *
 * <p>タグ・アンカー・別名・マージキー・2 つめの文書は受け付けない。任意の型を作らせず、別名の展開で膨らませないため。
 */
public final class DocumentParser {

    static final int MAX_DEPTH = 64;

    private static final String YAML_FIX = "YAML の書き方（字下げ・コロン・ハイフン・引用符）を確かめてください。";
    private static final String JSON_FIX = "JSON の書き方（括弧・カンマ・引用符）を確かめてください。";
    private static final Pattern NUMBER =
            Pattern.compile("[-+]?(\\.[0-9]+|[0-9]+(\\.[0-9]*)?)([eE][-+]?[0-9]+)?|0o[0-7]+|0x[0-9a-fA-F]+");

    private static final JsonFactory JSON = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxStringLength(InputText.MAX_BYTES)
                    .maxNameLength(InputText.MAX_BYTES)
                    .maxNestingDepth(MAX_DEPTH * 2)
                    .build())
            .build();

    private final Problems problems;

    private DocumentParser(Problems problems) {
        this.problems = problems;
    }

    /** これ以上読めない誤りを記録した後に、読むのをやめる。 */
    private static final class Stop extends RuntimeException {
        private Stop() {
            super(null, null, false, false);
        }
    }

    /** ファイルを読む。拡張子で形式を決める。読めなければ、誤りを記録して null を返す。中身のない文書も null。 */
    static DocNode read(Path file, Problems problems) {
        String text;
        try {
            text = InputText.readText(file);
        } catch (InputException e) {
            problems.addAll(e.problems());
            return null;
        }
        return InputText.hasExtension(file, ".json") ? parseJson(text, problems) : parseYaml(text, problems);
    }

    static DocNode parseYaml(String text, Problems problems) {
        LoadSettings settings = LoadSettings.builder()
                .setCodePointLimit(InputText.MAX_BYTES)
                .setUseMarks(true)
                .build();
        try {
            return new DocumentParser(problems)
                    .yamlDocument(new Parse(settings).parseString(text).iterator());
        } catch (Stop e) {
            return null;
        } catch (MarkedYamlEngineException e) {
            Integer line = e.getProblemMark().map(mark -> mark.getLine() + 1).orElse(null);
            problems.add(line, null, "YAML として読めません（" + DisplayText.quote(e.getProblem()) + "）。", YAML_FIX);
            return null;
        } catch (YamlEngineException e) {
            problems.add(null, null, "YAML として読めません（" + DisplayText.quote(e.getMessage()) + "）。", YAML_FIX);
            return null;
        }
    }

    private DocNode yamlDocument(Iterator<Event> events) {
        DocNode root = null;
        boolean read = false;
        while (events.hasNext()) {
            Event event = events.next();
            if (event instanceof DocumentStartEvent) {
                if (read) {
                    problems.add(
                            lineOf(event), null, "2 つめの文書（---）があります。", "1 つのファイルには 1 つの文書だけを書いてください。");
                    return root;
                }
                read = true;
                root = yamlNode(events.next(), events, 1);
            } else if (event instanceof StreamEndEvent) {
                break;
            }
        }
        return root;
    }

    private DocNode yamlNode(Event event, Iterator<Event> events, int depth) {
        int line = lineOf(event);
        if (event instanceof AliasEvent) {
            problems.add(line, null, "別名（*）は使えません。", "値をそのまま書くか、* で始まる文字列なら引用符で囲んでください。");
            return DocNode.broken(line);
        }
        checkDecoration((NodeEvent) event);
        if (event instanceof ScalarEvent scalar) {
            return DocNode.scalar(scalarType(scalar), line, scalar.getValue());
        }
        checkDepth(depth, line);
        return event instanceof MappingStartEvent
                ? yamlMapping(events, line, depth)
                : yamlSequence(events, line, depth);
    }

    private DocNode yamlSequence(Iterator<Event> events, int line, int depth) {
        List<DocNode> items = new ArrayList<>();
        for (Event event = events.next(); !(event instanceof SequenceEndEvent); event = events.next()) {
            items.add(yamlNode(event, events, depth + 1));
        }
        return DocNode.list(line, items);
    }

    private DocNode yamlMapping(Iterator<Event> events, int line, int depth) {
        Map<String, DocNode> entries = new LinkedHashMap<>();
        for (Event event = events.next(); !(event instanceof MappingEndEvent); event = events.next()) {
            DocNode key = yamlNode(event, events, depth + 1);
            DocNode value = yamlNode(events.next(), events, depth + 1);
            if (key.is(DocNode.Type.MAP) || key.is(DocNode.Type.LIST)) {
                problems.add(key.line(), null, "キーが文字列ではありません。", "キーは文字列で書いてください。");
            } else if (event instanceof ScalarEvent scalar && scalar.isPlain() && "<<".equals(key.text())) {
                problems.add(key.line(), null, "マージキー（<<）は使えません。", "項目をそのまま書いてください。");
            } else if (!key.is(DocNode.Type.BROKEN)) {
                putEntry(entries, key.text(), key.line(), value);
            }
        }
        return DocNode.map(line, entries);
    }

    private void checkDecoration(NodeEvent event) {
        if (event.getAnchor().isPresent()) {
            problems.add(lineOf(event), null, "アンカー（&）は使えません。", "& を消すか、& で始まる文字列なら引用符で囲んでください。");
        }
        Optional<String> tag =
                switch (event) {
                    case ScalarEvent scalar -> scalar.getTag();
                    case CollectionStartEvent collection -> collection.getTag();
                    default -> Optional.empty();
                };
        if (tag.isPresent()) {
            problems.add(lineOf(event), null, "タグ（!）は使えません。", "タグを消すか、! で始まる文字列なら引用符で囲んでください。");
        }
    }

    private static DocNode.Type scalarType(ScalarEvent scalar) {
        // key: のように値を書かないものは、空の文字列として扱う
        if (!scalar.isPlain() || scalar.getValue().isEmpty()) {
            return DocNode.Type.STRING;
        }
        return switch (scalar.getValue()) {
            case "~", "null", "Null", "NULL" -> DocNode.Type.NULL;
            case "true", "True", "TRUE", "false", "False", "FALSE" -> DocNode.Type.BOOLEAN;
            default ->
                NUMBER.matcher(scalar.getValue()).matches() ? DocNode.Type.NUMBER : DocNode.Type.STRING;
        };
    }

    private static int lineOf(Event event) {
        return event.getStartMark().map(Mark::getLine).orElse(0) + 1;
    }

    /** 読めなければ、誤りを記録して null を返す。中身のない文書も null。 */
    public static DocNode parseJson(String text, Problems problems) {
        try (JsonParser parser = JSON.createParser(ObjectReadContext.empty(), text)) {
            DocumentParser reader = new DocumentParser(problems);
            JsonToken first = parser.nextToken();
            if (first == null) {
                return null;
            }
            DocNode root = reader.jsonNode(first, parser, 1);
            if (parser.nextToken() != null) {
                problems.add(
                        parser.currentTokenLocation().getLineNr(), null, "JSON の値の後ろに余分な文字があります。", JSON_FIX);
            }
            return root;
        } catch (Stop e) {
            return null;
        } catch (JacksonException e) {
            Integer line = e.getLocation() == null ? null : e.getLocation().getLineNr();
            problems.add(
                    line, null, "JSON として読めません（" + DisplayText.quote(e.getOriginalMessage()) + "）。", JSON_FIX);
            return null;
        }
    }

    private DocNode jsonNode(JsonToken token, JsonParser parser, int depth) {
        int line = parser.currentTokenLocation().getLineNr();
        switch (token) {
            case START_OBJECT -> {
                checkDepth(depth, line);
                Map<String, DocNode> entries = new LinkedHashMap<>();
                while (parser.nextToken() != JsonToken.END_OBJECT) {
                    String key = parser.currentName();
                    int keyLine = parser.currentTokenLocation().getLineNr();
                    putEntry(entries, key, keyLine, jsonNode(parser.nextToken(), parser, depth + 1));
                }
                return DocNode.map(line, entries);
            }
            case START_ARRAY -> {
                checkDepth(depth, line);
                List<DocNode> items = new ArrayList<>();
                for (JsonToken t = parser.nextToken(); t != JsonToken.END_ARRAY; t = parser.nextToken()) {
                    items.add(jsonNode(t, parser, depth + 1));
                }
                return DocNode.list(line, items);
            }
            case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> {
                return DocNode.scalar(DocNode.Type.NUMBER, line, parser.getString());
            }
            case VALUE_TRUE, VALUE_FALSE -> {
                return DocNode.scalar(DocNode.Type.BOOLEAN, line, parser.getString());
            }
            case VALUE_NULL -> {
                return DocNode.scalar(DocNode.Type.NULL, line, "null");
            }
            default -> {
                return DocNode.scalar(DocNode.Type.STRING, line, parser.getString());
            }
        }
    }

    private void putEntry(Map<String, DocNode> entries, String key, int line, DocNode value) {
        if (entries.putIfAbsent(key, value) != null) {
            problems.add(
                    line, null, "同じキー「" + DisplayText.quote(key) + "」が重なっています。", "1 つの対応表の中では、同じキーを 1 度だけ書いてください。");
        }
    }

    private void checkDepth(int depth, int line) {
        if (depth > MAX_DEPTH) {
            problems.add(line, null, "入れ子が深すぎます（上限 " + MAX_DEPTH + " 段）。", "入れ子を浅くしてください。");
            throw new Stop();
        }
    }
}
