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

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.StreamDataWriter;
import org.snakeyaml.engine.v2.api.lowlevel.Serialize;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.emitter.Emitter;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;

/** エントリポイント定義のひな形。 */
public final class Template {

    private Template() {}

    public static String render(String toolVersion, List<Candidate> candidates) {
        StringBuilder text = new StringBuilder("# fsa ")
                .append(toolVersion)
                .append(" が出力したエントリポイント定義のひな形です。\n# 機能 ID と説明は仮の値です。直してから使ってください。\n");
        if (candidates.isEmpty()) {
            text.append("# 候補がありませんでした。機能を手で書いてください。\n");
        }
        List<Node> features = candidates.stream().map(Template::feature).toList();
        Node document = mapping("schemaVersion", string("1.0"), "features", sequence(features));

        DumpSettings settings = DumpSettings.builder()
                .setSplitLines(false)
                .setMaxSimpleKeyLength(128)
                .setUseUnicodeEncoding(true)
                .build();
        StreamDataWriter writer = new StreamDataWriter() {
            @Override
            public void write(String str) {
                text.append(str);
            }

            @Override
            public void write(String str, int off, int len) {
                text.append(str, off, off + len);
            }
        };
        Emitter emitter = new Emitter(settings, writer);
        new Serialize(settings).serializeOne(document).forEach(emitter::emit);
        return text.toString();
    }

    private static Node feature(Candidate candidate) {
        return mapping(
                "featureId",
                string(candidate.featureId()),
                "description",
                string(candidate.description()),
                "entrypoints",
                sequence(List.of(
                        mapping("method", string(candidate.signature().toString())))));
    }

    /** 名前と値を交互に並べて渡す。 */
    private static Node mapping(Object... namesAndValues) {
        List<NodeTuple> tuples = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            Node name = new ScalarNode(Tag.STR, (String) namesAndValues[i], ScalarStyle.PLAIN);
            tuples.add(new NodeTuple(name, (Node) namesAndValues[i + 1]));
        }
        return new MappingNode(Tag.MAP, tuples, FlowStyle.BLOCK);
    }

    private static Node sequence(List<Node> values) {
        return new SequenceNode(Tag.SEQ, values, FlowStyle.BLOCK);
    }

    /** 値は必ず引用符で囲み、記号や改行を含んでも 1 つの文字列として読み戻せるようにする。 */
    private static Node string(String value) {
        return new ScalarNode(Tag.STR, value, ScalarStyle.DOUBLE_QUOTED);
    }

    /** 既にあるファイルは（記号リンクも）決して上書きしない。書けなければ、途中まで書いたファイルを残さない。 */
    public static void write(Path file, String text) throws IOException {
        OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try (out) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }
}
