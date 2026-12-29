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

import static cherry.fsa.graph.Graphs.from;
import static cherry.fsa.graph.Graphs.unresolved;
import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.Severity;
import cherry.fsa.data.CallSite;
import cherry.fsa.measure.DeepStack;
import cherry.fsa.measure.Structure;
import com.github.javaparser.ast.Node;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CallGraphBuilderTest {

    @Nested
    class 呼び出し元と位置 {

        @Test
        void 初期化の中の呼び出しは_それを動かすメソッドのものとする() throws Exception {
            CallGraph graph = Graphs.of("""
                    class Registry { static Registry create() { return null; } static void boot() {} }
                    class Helper { void prepare() {} }
                    class Service { void handle(String id) {} void finish() {} }
                    class Batch {
                      static final Registry REGISTRY = Registry.create();
                      final Helper helper = new Helper();
                      final Service service;
                      { helper.prepare(); }
                      static { Registry.boot(); }
                      Batch(Service service) { this.service = service; }
                      Batch() { this(new Service()); }
                      void run(java.util.List<String> ids) {
                        ids.forEach(id -> service.handle(id));
                        Runnable task = new Runnable() { public void run() { service.finish(); } };
                      }
                    }
                    """);
            assertThat(from(graph, "Batch#<clinit>"))
                    .containsExactly("Registry#create() 1", "Registry#boot() 1");
            assertThat(from(graph, "Batch#<init>(Service)"))
                    .containsExactly("Helper#<init>() 1", "Helper#prepare() 1");
            assertThat(from(graph, "Batch#<init>()"))
                    .containsExactly("Batch#<init>(Service) 1", "Service#<init>() 1");
            assertThat(from(graph, "Batch#run"))
                    .containsExactly("Service#handle(String) 1", "Service#finish() 1");
            assertThat(graph.unresolved()).isEmpty();
        }

        @Test
        void メソッドの呼び出しの位置は名前の始まり() throws Exception {
            CallGraph graph = Graphs.of("class X {\n  X a() {\n    return this.b()\n      .b();\n  }\n  X b() { return this; }\n}\n");
            assertThat(graph.callSites()).extracting(CallSite::id).containsExactly("p/All.java:4:17", "p/All.java:5:8");
        }
    }

    @Nested
    class 上書きへの広げ {

        @Test
        void 実装のすべてと抽象メソッドの宣言につなぐ() throws Exception {
            CallGraph graph = Graphs.of("""
                    interface Pay { void pay(); }
                    class Card implements Pay { public void pay() {} }
                    class Bank implements Pay { public void pay() {} }
                    class Gold extends Card {}
                    abstract class Shape { abstract int area(); }
                    class Square extends Shape { int area() { return 1; } }
                    enum Op { ADD { int apply() { return 1; } }; abstract int apply(); }
                    interface Greeter { default String greet() { return "hi"; } }
                    class Loud implements Greeter {}
                    class Use {
                      void pay(Pay p, Gold g) { p.pay(); g.pay(); }
                      void ref(Shape s, Op op) { java.util.function.IntSupplier x = s::area; op.apply(); }
                      void greet(Greeter g, Loud l) { g.greet(); l.greet(); }
                    }
                    """);
            assertThat(from(graph, "Use#pay"))
                    .containsExactly("Bank#pay() 3", "Card#pay() 3", "Pay#pay() 3", "Card#pay() 1");
            assertThat(from(graph, "Use#ref"))
                    .containsExactly("Shape#area() 2", "Square#area() 2", "Op#apply() 2", "Op$ADD#apply() 2");
            assertThat(from(graph, "Use#greet")).containsExactly("Greeter#greet() 1", "Greeter#greet() 1");
            assertThat(graph.unresolved()).isEmpty();
        }

        @Test
        void 実装がなければ未解決にも残す() throws Exception {
            CallGraph graph = Graphs.of("""
                    interface Gateway { void send(); void stop(); }
                    interface Local { void a(); void b(); }
                    class Use {
                      void run(Gateway g, Local l) { g.send(); l.a(); }
                      Local make() { return new Local() { public void a() {} public void b() {} }; }
                    }
                    """);
            assertThat(from(graph, "Use#run")).containsExactly("Gateway#send() 1", "Local#a() 1");
            assertThat(unresolved(graph)).containsExactly("NO_IMPLEMENTATION g.send()");
            assertThat(graph.diagnostics()).singleElement().satisfies(d -> {
                assertThat(d.severity()).isEqualTo(Severity.WARNING);
                assertThat(d.message()).isEqualTo("NO_IMPLEMENTATION: g.send()");
            });
        }

        @Test
        void ラムダ式で実装できるインターフェースは未解決にしない() throws Exception {
            CallGraph graph = Graphs.of("""
                    interface Hook { void fire(); }
                    class Use { final Hook hook = () -> {}; void run() { hook.fire(); } }
                    """);
            assertThat(from(graph, "Use#run")).containsExactly("Hook#fire() 1");
            assertThat(graph.unresolved()).isEmpty();
        }

        @Test
        void 型引数を当てはめて上書きを判定する() throws Exception {
            CallGraph graph = Graphs.of("""
                    interface Handler<T> { void handle(T t); }
                    class Orders implements Handler<String> {
                      public void handle(String s) {}
                      public void handle(Integer i) {}
                    }
                    abstract class Base<T> { public void handle(T t) {} }
                    class Mixed extends Base<Long> implements Handler<Long> {}
                    class Raw implements Handler { public void handle(Object o) {} }
                    class Use { void run(Handler<?> h, Handler<String> s) { s.handle("a"); } }
                    """);
            assertThat(from(graph, "Use#run"))
                    .containsExactly(
                            "Base#handle(Object) 4",
                            "Handler#handle(Object) 4",
                            "Orders#handle(String) 4",
                            "Raw#handle(Object) 4");
        }

        @Test
        void JDKのメソッドもソースの上書きへ広げる() throws Exception {
            CallGraph graph = Graphs.of("""
                    class Job implements Runnable { public void run() {} }
                    abstract class Base implements Runnable {}
                    class Impl extends Base { public void run() { help(); } void help() {} }
                    class Names extends java.util.ArrayList<String> {
                      @Override public boolean add(String s) { return super.add(s.trim()); }
                      public boolean add(int x) { return false; }
                    }
                    class Foo { @Override public String toString() { return ""; } }
                    class Use {
                      void run(Runnable r, Base b, java.util.List<String> list) { r.run(); b.run(); list.add("y"); }
                      void object(Object o, Foo f) { o.toString(); f.toString(); }
                      <R extends Runnable> void bound(R job) { job.run(); }
                    }
                    """);
            assertThat(from(graph, "Use#run"))
                    .containsExactly("Impl#run() 2", "Job#run() 2", "Impl#run() 1", "Names#add(String) 1");
            assertThat(from(graph, "Use#object")).containsExactly("Foo#toString() 1");
            assertThat(from(graph, "Use#bound")).containsExactly("Impl#run() 2", "Job#run() 2");
            assertThat(from(graph, "Names")).isEmpty();
        }
    }

    @Nested
    class コンストラクタ {

        @Test
        void recordの正準コンストラクタとコンパクトコンストラクタ() throws Exception {
            CallGraph graph = Graphs.of("""
                    record Plain(String name, int size) {}
                    record Pair(String name, int n) {
                      Pair {}
                      Pair(int n, String name) { this(name, n); }
                      Pair(String name, long n) { this(name, (int) n); }
                    }
                    class Use {
                      void run() { new Plain("p", 3); new Pair("k", 3); new Pair("k", 3L); new Pair(1, "k"); }
                    }
                    """);
            assertThat(from(graph, "Use#run"))
                    .containsExactly(
                            "Plain#<init>(String,int) 1",
                            "Pair#<init>(String,int) 1",
                            "Pair#<init>(String,long) 1",
                            "Pair#<init>(int,String) 1");
            assertThat(from(graph, "Pair")).containsOnly("Pair#<init>(String,int) 1").hasSize(2);
            assertThat(graph.syntheticMethods())
                    .extracting(MethodSignature::text)
                    .containsExactly("p.Plain#<init>(java.lang.String,int)", "p.Use#<init>()");
        }

        @Test
        void 入れ子のenumとrecordのthisを外側のクラスに当てない() throws Exception {
            CallGraph graph = Graphs.of("""
                    class Outer {
                      Outer(String name, int rank) {}
                      enum Color {
                        RED("r"), GREEN("g", 1);
                        Color(String name) { this(name, 0); }
                        Color(String name, int rank) {}
                      }
                      static void points() {
                        record Point(String name, int n) { Point(String name) { this(name, 0); } }
                        new Point("q");
                      }
                    }
                    """);
            assertThat(from(graph, "Outer$Color#<clinit>"))
                    .containsExactly("Outer$Color#<init>(String) 1", "Outer$Color#<init>(String,int) 1");
            assertThat(from(graph, "Outer$Color#<init>")).containsExactly("Outer$Color#<init>(String,int) 1");
            assertThat(from(graph, "Outer#points")).isEmpty();
            assertThat(graph.unresolved()).isEmpty();
        }

        @Test
        void 書かれていないsuperの呼び出し() throws Exception {
            CallGraph graph = Graphs.of("""
                    class Parent { Parent() {} }
                    class Child extends Parent { Child() {} }
                    class Kid extends Parent {}
                    class Grand extends Kid { Grand(int a) { super(); } }
                    class Late extends Parent { Late(int a) { if (a < 0) { throw new IllegalArgumentException(); } super(); } }
                    class Ext extends java.util.ArrayList<String> { Ext() {} }
                    """);
            assertThat(from(graph, "Child")).containsExactly("Parent#<init>() 1");
            assertThat(from(graph, "Kid")).containsExactly("Parent#<init>() 1");
            assertThat(from(graph, "Grand")).containsExactly("Kid#<init>() 1");
            assertThat(from(graph, "Late")).containsExactly("Parent#<init>() 1");
            assertThat(from(graph, "Ext")).isEmpty();
        }

        @Test
        void コンストラクタ参照は受け取る関数型から選ぶ() throws Exception {
            CallGraph graph = Graphs.of("""
                    import java.util.function.*;
                    class A { A() {} }
                    class B {}
                    record Pt(int x) {}
                    class C { C(int a) {} C(String s) {} }
                    class Use {
                      void run() {
                        Supplier<A> a = A::new;
                        Supplier<B> b = B::new;
                        Function<Integer, Pt> pt = Pt::new;
                        Function<String, C> c = C::new;
                        java.util.stream.Stream.of(1, 2).map(C::new).toList();
                        Function<Integer, String[]> array = String[]::new;
                        Supplier<Missing> missing = Missing::new;
                      }
                    }
                    """);
            assertThat(from(graph, "Use#run"))
                    .containsExactly(
                            "A#<init>() 1", "B#<init>() 1", "Pt#<init>(int) 1", "C#<init>(String) 1", "C#<init>(int) 1");
            assertThat(unresolved(graph)).containsExactly("NOT_IN_SOURCE Missing::new");
        }
    }

    @Nested
    class 資源のclose {

        @Test
        void 資源の型のcloseにつなぐ() throws Exception {
            CallGraph graph = Graphs.of("""
                    class Base implements AutoCloseable { public void close() {} }
                    class Sub extends Base { @Override public void close() {} }
                    class In extends java.io.InputStream { public int read() { return 0; } @Override public void close() {} }
                    final class Res implements AutoCloseable { public void close() {} }
                    class Use {
                      void base(Base b) { try (b) {} }
                      void jdk(java.io.InputStream s) throws Exception { try (java.io.InputStream in = s) {} }
                      void two(Res r) { try (final Res a = r; var c = r) {} }
                      void missing(org.missing.Thing t) { try (org.missing.Thing u = t) {} }
                    }
                    """);
            assertThat(from(graph, "Use#base")).containsExactly("Base#close() 2", "Sub#close() 2");
            assertThat(from(graph, "Use#jdk")).containsExactly("In#close() 1");
            assertThat(from(graph, "Use#two")).containsExactly("Res#close() 1", "Res#close() 1");
            assertThat(unresolved(graph)).containsExactly("NOT_IN_SOURCE org.missing.Thing u = t");
        }
    }

    @Nested
    class 自前の解決 {

        @Test
        void 部品で決まらなければ引数の型から選ぶ() throws Exception {
            CallGraph graph = Graphs.of("""
                    import org.lib.*;
                    class Shape {}
                    class Square extends Shape {}
                    class Canvas {
                      void draw(Shape s) {} void draw(Thing t) {}
                      void keep(Object v) {} void keep(Thing t) {}
                      void count(long n) {} void count(Thing t) {}
                    }
                    class S extends java.util.ArrayList<String> { public boolean add(int x) { return true; } }
                    record Box(Square item, Thing thing) {}
                    class Use {
                      void run(Canvas c, Square q, S s, Thing thing, Object o) {
                        c.draw(q); c.keep(2); c.draw(thing);
                        try { q.hashCode(); } catch (LibException e) { report(e); }
                        if (o instanceof Box(var item, var other)) { c.draw(item); }
                        c.count(3); s.add(Lib.name());
                      }
                      void report(LibException e) {}
                    }
                    """);
            assertThat(from(graph, "Use#run"))
                    .containsExactly(
                            "Canvas#draw(Shape) 1",
                            "Canvas#keep(Object) 1",
                            "Canvas#draw(org.lib.Thing) 1",
                            "Use#report(org.lib.LibException) 1",
                            "Canvas#draw(Shape) 1");
            assertThat(unresolved(graph))
                    .containsExactly("AMBIGUOUS c.count(3)", "NOT_IN_SOURCE s.add(Lib.name())", "NOT_IN_SOURCE Lib.name()");
        }

        @Test
        void 理由を見分ける() throws Exception {
            CallGraph graph = Graphs.of("""
                    import org.lib.Lib;
                    class Dyn {
                      org.external.Client client;
                      void run(StringBuilder text) throws Exception {
                        Class.forName("a.Dyn").getMethod("run").invoke(this);
                        client.send();
                        text.append(Lib.name());
                        Lib.create().start();
                      }
                    }
                    """);
            assertThat(unresolved(graph))
                    .containsExactly(
                            "DYNAMIC Class.forName(\"a.Dyn\")",
                            "DYNAMIC Class.forName(\"a.Dyn\").getMethod(\"run\").invoke(this)",
                            "NOT_IN_SOURCE client.send()",
                            "NOT_IN_SOURCE text.append(Lib.name())",
                            "NOT_IN_SOURCE Lib.name()",
                            "NOT_IN_SOURCE Lib.create()",
                            "RECEIVER_UNKNOWN Lib.create().start()");
            assertThat(graph.externalCallCount()).isEqualTo(1);
        }
    }

    @Test
    void 書かれたrecordの読み出しへつなぎ_暗黙の読み出しは外部とする() throws Exception {
        CallGraph graph = Graphs.of("""
                record R<T>(T ref, byte[] bytes) { public byte[] bytes() { return bytes.clone(); } }
                class Use { void run(R<String> r) { r.ref(); r.bytes(); } }
                """);
        assertThat(from(graph, "Use#run")).containsExactly("R#bytes() 1");
        assertThat(graph.externalCallCount()).isEqualTo(2);
    }

    @Test
    void 同じ名前の型は呼び出し元のモジュールのものを選ぶ() throws Exception {
        CallGraph graph = Graphs.of("""
                // a/src/main/java/p/X.java
                package p; class X { static void m() {} }
                // a/src/main/java/p/UseA.java
                package p; class UseA { void run() { X.m(); } }
                // b/src/main/java/p/X.java
                package p; class X { static void m() {} }
                // b/src/main/java/p/UseB.java
                package p; class UseB { void run() { X.m(); } }
                // c/src/main/java/p/UseC.java
                package p; class UseC { void run() { X.m(); } }
                """);
        assertThat(from(graph, "UseA")).containsExactly("X#m() 1");
        assertThat(from(graph, "UseB")).containsExactly("X@b/src/main/java/p/X.java:1#m() 1");
        assertThat(unresolved(graph)).containsExactly("AMBIGUOUS X.m()");
    }

    @Test
    void 依存JARの型を使い_壊れたJARは飛ばす(@TempDir Path directory) throws Exception {
        String source = "class Use { void run(org.assertj.core.api.StringAssert a) { a.isEqualTo(\"x\").isNotNull(); } }\n";
        assertThat(Graphs.of(source).unresolved()).hasSize(2);
        Path broken = Files.writeString(directory.resolve("broken.jar"), "not a jar");
        Path assertj = Stream.of(System.getProperty("java.class.path").split(File.pathSeparator))
                .filter(path -> path.contains("assertj-core"))
                .map(Path::of)
                .findFirst()
                .orElseThrow();
        CallGraph graph = Graphs.of(source, broken, assertj);
        assertThat(graph.unresolved()).isEmpty();
        assertThat(graph.externalCallCount()).isEqualTo(2);
        assertThat(graph.diagnostics())
                .singleElement()
                .satisfies(d -> assertThat(d.kind()).isEqualTo(DiagnosticKind.CLASSPATH_ENTRY_SKIPPED));
    }

    @Test
    void 依存JARのbridgeメソッドで解決に失敗しない(@TempDir Path directory) throws Exception {
        Path lib = Files.writeString(directory.resolve("Rows.java"), """
                package lib;
                public interface Rows<T, K> extends Base<T, K> { java.util.List<T> find(Iterable<K> keys); }
                interface Base<T, K> { Iterable<T> find(Iterable<K> keys); }
                """);
        assertThat(ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, "-d", directory.toString(), lib.toString()))
                .isZero();
        Path jar = directory.resolve("lib.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (String name : List.of("lib/Rows.class", "lib/Base.class")) {
                out.putNextEntry(new ZipEntry(name));
                out.write(Files.readAllBytes(directory.resolve(name)));
            }
        }
        // 候補の順序は呼び出しごとに変わりうるので、くり返して確かめる
        String source = "interface Users extends lib.Rows<String, Long> {}\n"
                + "class Use { void run(Users users, java.util.List<Long> ids) { "
                + "users.find(ids).size(); ".repeat(50) + "} }\n";
        CallGraph graph = Graphs.of(source, jar);
        assertThat(graph.unresolved()).isEmpty();
        assertThat(graph.externalCallCount()).isEqualTo(100);
    }

    @Test
    void 構文木に型の解決の部品を残さない() throws Exception {
        Structure structure = Graphs.structure("class A { void m() { m(); } }\n");
        CallGraph first = DeepStack.call(() -> CallGraphBuilder.build(structure, List.of()));
        assertThat(structure.syntaxTrees().values())
                .noneMatch(unit -> unit.containsData(Node.SYMBOL_RESOLVER_KEY));
        assertThat(DeepStack.call(() -> CallGraphBuilder.build(structure, List.of()))).isEqualTo(first);
    }

    @Test
    void 長い式でもあふれない() throws Exception {
        CallGraph graph = Graphs.of("class A { String m() { return m()" + " + \"b\"".repeat(20_000) + "; } }\n");
        assertThat(from(graph, "A#m")).containsExactly("A#m() 1");
    }
}
