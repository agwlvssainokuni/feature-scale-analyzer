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

package cherry.fsa.graph;

import cherry.fsa.core.MethodSelector;
import cherry.fsa.measure.DeepStack;
import cherry.fsa.measure.LineProfile;
import cherry.fsa.measure.SourceText;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.StructureAnalyzer;
import cherry.fsa.scan.SourceFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 文字列のソースからコールグラフを作り、比べやすい形にする。 */
public final class Graphs {

    private static final Pattern PATH = Pattern.compile("(?m)^// (\\S+\\.java)$");

    private Graphs() {}

    public static Structure structure(String sources, MethodSelector... entrypoints) throws Exception {
        List<SourceText> texts = new ArrayList<>();
        Matcher matcher = PATH.matcher(sources);
        List<int[]> bounds = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        while (matcher.find()) {
            bounds.add(new int[] {matcher.start(), matcher.end() + 1});
            paths.add(matcher.group(1));
        }
        if (paths.isEmpty()) {
            texts.add(text("p/All.java", "package p;\n" + sources));
        }
        for (int i = 0; i < paths.size(); i++) {
            int end = i + 1 < bounds.size() ? bounds.get(i + 1)[0] : sources.length();
            texts.add(text(paths.get(i), sources.substring(bounds.get(i)[1], end)));
        }
        return DeepStack.call(() -> StructureAnalyzer.analyze(texts, List.of(entrypoints)));
    }

    private static SourceText text(String path, String source) {
        return new SourceText(
                new SourceFile(path, Path.of(path), "."),
                LineProfile.classify(source.getBytes(StandardCharsets.UTF_8)),
                null);
    }

    /**
     * {@code // パス.java} の行で区切ったソースを解析する。区切りがなければ、パッケージ p の 1 つのファイルとする。
     */
    static CallGraph of(String sources, Path... classpath) throws Exception {
        Structure structure = structure(sources);
        return DeepStack.call(() -> CallGraphBuilder.build(structure, List.of(classpath)));
    }

    public static CallGraph graph(Structure structure) throws Exception {
        return DeepStack.call(() -> CallGraphBuilder.build(structure, List.of()));
    }

    /** 名前が caller のメソッドからの呼び出し先と、その数。パッケージ p の名前は省く。 */
    static List<String> from(CallGraph graph, String caller) {
        return graph.callSites().stream()
                .filter(site -> short_(site.caller().text()).startsWith(caller))
                .map(site -> short_(site.callee().text()) + " " + site.dispatchTargetCount())
                .toList();
    }

    static List<String> unresolved(CallGraph graph) {
        return graph.unresolved().stream()
                .map(call -> call.reason() + " " + call.expression())
                .toList();
    }

    private static String short_(String signature) {
        return signature.replace("p.", "").replace("java.lang.", "");
    }
}
