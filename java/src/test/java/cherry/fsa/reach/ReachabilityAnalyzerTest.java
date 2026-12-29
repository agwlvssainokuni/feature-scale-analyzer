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

package cherry.fsa.reach;

import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.core.MethodSelector;
import cherry.fsa.data.Reach;
import cherry.fsa.graph.Graphs;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.measure.Structure;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ReachabilityAnalyzerTest {

    /** @param features 「機能の ID 起点 起点 ...」。起点の型のパッケージ p は省く */
    private static ReachResult analyze(String source, String... features) throws Exception {
        List<FeatureDefinition> definitions = new ArrayList<>();
        List<MethodSelector> all = new ArrayList<>();
        for (String feature : features) {
            String[] words = feature.split(" ");
            List<MethodSelector> entrypoints = new ArrayList<>();
            for (int i = 1; i < words.length; i++) {
                entrypoints.add(MethodSelector.parse("p." + words[i]));
            }
            definitions.add(new FeatureDefinition(words[0], null, entrypoints));
            all.addAll(entrypoints);
        }
        Structure structure = Graphs.structure(source, all.toArray(MethodSelector[]::new));
        return ReachabilityAnalyzer.analyze(structure, Graphs.graph(structure), definitions);
    }

    /** 「機能 種別 呼び出し回数 最短経路」。 */
    private static List<String> lines(ReachResult result) {
        return result.reaches().stream().map(ReachabilityAnalyzerTest::line).toList();
    }

    private static String line(Reach reach) {
        String path = reach.shortestPath().stream().map(Object::toString).collect(Collectors.joining(" > "));
        return reach.featureId() + " " + reach.kind() + " " + reach.callCount() + " "
                + path.replace("p.", "").replace("java.lang.", "");
    }

    @Test
    void 呼び出し回数は_到達した呼び出し元の呼び出し箇所だけを数える() throws Exception {
        ReachResult result = analyze("""
                class A {
                  void entry() { target(); target(); loop(); }
                  void outsider() { target(); }
                  void target() {}
                  void loop() { loop(); }
                }
                """, "F A#entry");
        assertThat(lines(result))
                .containsExactly(
                        "F ENTRY_POINT 0 A#entry()", "F DIRECT 2 A#entry() > A#loop()", "F DIRECT 2 A#entry() > A#target()");
    }

    @Test
    void 最短経路は距離とシグネチャの順で決まり_staticの初期化もたどる() throws Exception {
        String source = """
                class Entry { public void e() { B.b(); A.a(); X.m(); new Holder().use(); } }
                class A { static void a() { C.c(); } }
                class B { static void b() { C.c(); } }
                class C { static void c() {} }
                class X { static final int VALUE = Y.n(); static void m() {} }
                class Y { static int n() { return 1; } }
                class Holder { private int value; void use() {} public int getValue() { return value; } }
                """;
        ReachResult result = analyze(source, "BOTH Entry#e C#c()", "PATHS Entry#e");
        assertThat(lines(result))
                .contains(
                        "PATHS DIRECT 2 Entry#e() > A#a() > C#c()",
                        "PATHS DIRECT 1 Entry#e() > X#m() > X#<clinit>() > Y#n()",
                        "PATHS IMPLICIT_CLASS_FALLBACK 0 Entry#e() > Holder#use() > Holder#getValue()",
                        "BOTH ENTRY_POINT 2 C#c()")
                .noneMatch(line -> line.endsWith("<clinit>()") || line.endsWith("Holder#<init>()"));
    }

    @Test
    void 親のクラスのstaticの初期化もたどるが_インターフェースはたどらない() throws Exception {
        ReachResult result = analyze("""
                class P { static int p = Log.p(); }
                interface I { int I0 = Log.i(); }
                class X extends P implements I { static int x = Log.x(); static void m() {} }
                class Log { static int p() { return 1; } static int i() { return 1; } static int x() { return 1; } }
                """, "F X#m");
        assertThat(lines(result))
                .containsExactly(
                        "F DIRECT 1 X#m() > X#<clinit>() > P#<clinit>() > Log#p()",
                        "F DIRECT 1 X#m() > X#<clinit>() > Log#x()",
                        "F ENTRY_POINT 0 X#m()");
    }

    @Test
    void 呼び出し元のないgetterとDIのコンストラクタを_同じ型を使う機能に紐づける() throws Exception {
        ReachResult result = analyze("""
                @org.springframework.web.bind.annotation.RestController
                class OrderController {
                  private final OrderService service;
                  OrderController(OrderService service) { this.service = service; }
                  void order() { service.place(); }
                }
                @org.springframework.stereotype.Service
                class OrderService {
                  private final Repo repo;
                  private String name; private long id; private Object next;
                  OrderService(Repo repo) { this.repo = repo; Audit.log(); }
                  void place() {}
                  public String getName() { return name; }
                  public long getId() { return id; }
                }
                class Audit { private int count; static void log() {} public int getCount() { return count; } }
                class Batch { void run(OrderService s) { s.getId(); } }
                class Repo {}
                class Report { private String title; public String getTitle() { return title; } }
                """, "ORDER OrderController#order", "OTHER Batch#run");
        assertThat(lines(result).stream().filter(line -> line.startsWith("ORDER")))
                .containsExactly(
                        "ORDER IMPLICIT_CLASS_FALLBACK 0 OrderController#order() > OrderService#place() > OrderService#<init>(Repo) > Audit#log() > Audit#getCount()",
                        "ORDER DIRECT 1 OrderController#order() > OrderService#place() > OrderService#<init>(Repo) > Audit#log()",
                        "ORDER IMPLICIT_CLASS_FALLBACK 0 OrderController#order() > OrderController#<init>(OrderService)",
                        "ORDER ENTRY_POINT 0 OrderController#order()",
                        "ORDER IMPLICIT_CLASS_FALLBACK 0 OrderController#order() > OrderService#place() > OrderService#<init>(Repo)",
                        "ORDER IMPLICIT_CLASS_FALLBACK 0 OrderController#order() > OrderService#place() > OrderService#getName()",
                        "ORDER DIRECT 1 OrderController#order() > OrderService#place()");
    }

    @Test
    void 引数を省いた起点はすべてのオーバーロードに当て_見つからない起点は記録して続ける() throws Exception {
        ReachResult result = analyze("""
                class A { A() {} A(int x) {} void m() {} void m(int x) {} void n(int x) {} }
                """, "F A#m A#<init> A#n() B#m", "EMPTY C#c");
        assertThat(result.reaches())
                .extracting(reach -> reach.signature().text())
                .containsExactly("p.A#<init>()", "p.A#<init>(int)", "p.A#m()", "p.A#m(int)");
        assertThat(result.missing())
                .extracting(missing -> missing.featureId() + " " + missing.selector())
                .containsExactly("F p.A#n()", "F p.B#m", "EMPTY p.C#c");
    }
}
