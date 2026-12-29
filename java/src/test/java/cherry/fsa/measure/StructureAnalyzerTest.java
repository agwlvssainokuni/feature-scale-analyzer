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

package cherry.fsa.measure;

import cherry.fsa.data.FileMeasure;
import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.ImplicitRole;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.scan.SourceFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StructureAnalyzerTest {

    /** パスと中身を交互に並べる。 */
    private static Structure analyze(List<MethodSelector> entrypoints, String... pathsAndTexts) throws Exception {
        List<SourceText> sources = new ArrayList<>();
        for (int i = 0; i < pathsAndTexts.length; i += 2) {
            SourceFile file = new SourceFile(pathsAndTexts[i], Path.of(pathsAndTexts[i]), ".");
            byte[] bytes = pathsAndTexts[i + 1].getBytes(StandardCharsets.UTF_8);
            sources.add(new SourceText(file, LineProfile.classify(bytes), null));
        }
        return DeepStack.call(() -> StructureAnalyzer.analyze(sources, entrypoints));
    }

    private static List<String> signatures(Structure structure) {
        return structure.methods().stream().map(MethodUnit::toString).toList();
    }

    private static MethodUnit method(Structure structure, String signature) {
        return structure.methods().stream()
                .filter(m -> m.toString().equals(signature))
                .findFirst()
                .orElseThrow(() -> new AssertionError(signature + " not in " + structure.methods()));
    }

    @Test
    void シグネチャの書き方() throws Exception {
        Structure structure = analyze(List.of(), "a/All.java", """
                package a;
                import java.util.Map;
                import x.y.*;
                class C<T extends Number & Runnable> {
                  void m(java.util.List<String> xs, int... n) {}
                  <E> void g(T t, E[] e, Map.Entry<E, T> entry, Outer.Inner i, java.util.Map.Entry f, Lib l, int b[]) {}
                }
                class Outer { class Inner { Inner(String s) {} } }
                record R<T extends Number>(Map.Entry<String, T> e, T... ts) { R { } }
                @interface Tag { String value() default ""; }
                enum Op { PLUS { int f(Op o) { return 1; } }, MINUS; int f(Op o) { return 0; } }
                """);
        assertThat(signatures(structure)).containsExactly(
                "a.C#g(java.lang.Number,java.lang.Object[],java.util.Map$Entry,a.Outer$Inner,java.util.Map$Entry,x.y.Lib,int[])",
                "a.C#m(java.util.List,int[])",
                "a.Op#f(a.Op)",
                "a.Op$PLUS#f(a.Op)",
                "a.Outer$Inner#<init>(java.lang.String)",
                "a.R#<init>(java.util.Map$Entry,java.lang.Number[])",
                "a.Tag#value()");
        assertThat(structure.types()).extracting(TypeUnit::fqcn)
                .containsExactly("a.C", "a.Op", "a.Op$PLUS", "a.Outer", "a.Outer$Inner", "a.R", "a.Tag");
        assertThat(structure.types().get(2).supertypes()).containsExactly("a.Op");
        assertThat(structure.types().get(2).enclosingType()).isEqualTo("a.Op");
    }

    @Test
    void 行を直後のコードに振り分ける() throws Exception {
        Structure structure = analyze(List.of(), "A.java", """
                // license

                package a;

                /** type */
                class A {
                  // field
                  Runnable r = () -> { };

                  /** doc */
                  @Deprecated
                  void m() {
                    new Object() {
                      void inner() {}
                    };

                  }

                  void one() {} void two() {}
                  void three() {
                  } int x;
                  // tail
                }

                // end
                """);
        assertThat(method(structure, "a.A#m()").inMethod()).isEqualTo(new LineCounts(6, 1, 2));
        assertThat(method(structure, "a.A#m()").startLine()).isEqualTo(11);
        assertThat(method(structure, "a.A#one()").inMethod()).isEqualTo(new LineCounts(1, 0, 1));
        assertThat(method(structure, "a.A#two()").inMethod()).isEqualTo(LineCounts.ZERO);
        assertThat(method(structure, "a.A#three()").inMethod()).isEqualTo(new LineCounts(2, 0, 0));
        assertThat(structure.methods()).hasSize(4);
        FileMeasure file = structure.files().getFirst();
        assertThat(file.outsideMethod()).isEqualTo(new LineCounts(4, 4, 2));
        assertThat(file.unattributed()).isEqualTo(new LineCounts(0, 1, 1));
        assertThat(file.inMethod().plus(file.outsideMethod()).plus(file.unattributed()))
                .isEqualTo(file.totals());
    }

    @Test
    void 解析できないファイルは全行をメソッド外にして続ける() throws Exception {
        Structure structure = analyze(
                List.of(),
                "Bad.java", "class Bad { void m() { int x = ; } }\n// c\n",
                "Deep.java", "class Deep { int x = " + "(".repeat(1001) + "1" + ")".repeat(1001) + "; }\n",
                "Good.java", "class Good { void m() {} }\n",
                "Long.java", "class Long { String m() { return \"a\"" + " + \"b\"".repeat(3000) + "; } }\n");
        assertThat(structure.files()).extracting(FileMeasure::isParsed).containsExactly(false, false, true, true);
        assertThat(structure.files().get(0).outsideMethod()).isEqualTo(new LineCounts(1, 1, 0));
        assertThat(structure.files().get(1).failureReason())
                .isEqualTo("nesting too deep: 1002 levels of brackets (limit 1000)");
        assertThat(signatures(structure)).containsExactly("Good#m()", "Long#m()");
        assertThat(structure.diagnostics()).extracting(Diagnostic::relativePath).containsExactly("Bad.java", "Deep.java");
    }

    @Test
    void 重なる型とメソッドを区別し_起点に当てはめない() throws Exception {
        String source = "package a; class A { void m() {}\n void m() {} class B { void n() {} } }\n";
        Structure structure = analyze(
                List.of(MethodSelector.parse("a.A#m"), MethodSelector.parse("a.A$B#n")),
                "a1/A.java", source, "m 2/A.java", source);
        assertThat(signatures(structure)).containsExactly(
                "a.A#m()",
                "a.A$B#n()",
                "a.A$B@m%202/A.java:2#n()",
                "a.A@a1/A.java:2#m()",
                "a.A@m%202/A.java:1#m()",
                "a.A@m%202/A.java:1@m%202/A.java:2#m()");
        assertThat(structure.methods())
                .filteredOn(m -> m.implicitRole() == ImplicitRole.ENTRY_POINT)
                .extracting(MethodUnit::toString)
                .containsExactly("a.A#m()", "a.A$B#n()");
        assertThat(structure.diagnostics()).hasSize(4);
    }

    @Test
    void 暗黙の役割() throws Exception {
        Structure structure = analyze(List.of(), "A.java", """
                package a;
                import org.springframework.beans.factory.annotation.Autowired;
                import org.springframework.stereotype.Service;
                @Service @interface UseCase {}
                @UseCase class S { S() {} S(int a) {} }
                class P {
                  int x; Boolean ok; static int z;
                  @Autowired P(int x) {}
                  P() {}
                  int getX() { return this.x; }
                  Boolean isOk() { return ok; }
                  int isX() { return x; }
                  int getY() { return y; }
                  static int getZ() { return z; }
                  int getter() { return x; }
                  void setX(int x) { this.x = x; }
                  void setOk(Boolean b) { ok = b; }
                  void setZ(int z) { z = z; }
                  void setY(int y) { this.x = y + 1; }
                }
                record Q(int v) { Q {} int getV() { return v; } }
                """);
        assertThat(structure.methods())
                .filteredOn(m -> m.implicitRole() == ImplicitRole.GETTER_SETTER)
                .extracting(m -> m.signature().name())
                .containsExactly("getX", "isOk", "setOk", "setX", "getV");
        assertThat(structure.methods())
                .filteredOn(m -> m.implicitRole() == ImplicitRole.INJECT_CONSTRUCTOR)
                .extracting(MethodUnit::toString)
                .containsExactly("a.P#<init>(int)", "a.S#<init>(int)");
        assertThat(structure.types()).filteredOn(TypeUnit::isSpringComponent).extracting(TypeUnit::fqcn)
                .containsExactly("a.S", "a.UseCase");
    }
}
