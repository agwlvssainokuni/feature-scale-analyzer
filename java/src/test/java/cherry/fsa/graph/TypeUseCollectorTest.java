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

import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.measure.DeepStack;
import cherry.fsa.measure.Structure;
import java.util.List;
import org.junit.jupiter.api.Test;

class TypeUseCollectorTest {

    /** 「ファイル 使うメソッド」。パッケージ p の名前は省く。 */
    private static List<String> uses(String sources) throws Exception {
        Structure structure = Graphs.structure(sources);
        return DeepStack.call(() -> TypeUseCollector.collect(structure)).stream()
                .map(use -> use.relativePath() + " " + use.user().text())
                .map(line -> line.replace("p.", "").replace("java.lang.", ""))
                .toList();
    }

    @Test
    void 型の名前を書いたメソッドを集める() throws Exception {
        assertThat(uses("""
                // Status.java
                package p;
                enum Status { NEW, DONE; static final int MAX = 9; }
                // Mark.java
                package p;
                @interface Mark {}
                // A.java
                package p;
                import q.B;
                class A {
                  void argument(java.util.List<Status[]> list) {}
                  Status result() { return null; }
                  void constant() { int max = Status.MAX; }
                  void method() { Status.valueOf("NEW"); }
                  void reference() { Runnable r = Status::values; }
                  void literal() { Object c = Status.class; }
                  void local() { new Object() { Status status; }; }
                  void pattern(Object o) { if (o instanceof Status s) {} }
                  @Mark void annotated() {}
                  /** {@link Status} */ void comment() { String text = "Status"; }
                  void variable(int status) { int x = status; }
                  <Status> void typeVariable(Status s) {}
                  void other(B.Status s) {}
                }
                // q/B.java
                package q;
                public class B { public enum Status { X } void sameName() { Status s = Status.X; p.Status t = p.Status.NEW; } }
                """))
                .containsExactly(
                        "Mark.java A#annotated()",
                        "Status.java A#argument(java.util.List)",
                        "Status.java A#constant()",
                        "Status.java A#literal()",
                        "Status.java A#local()",
                        "Status.java A#method()",
                        "Status.java A#pattern(Object)",
                        "Status.java A#reference()",
                        "Status.java A#result()",
                        "Status.java q.B#sameName()");
    }

    @Test
    void staticのimportと入れ子の型も名前で見つける() throws Exception {
        assertThat(uses("""
                // Limits.java
                package p;
                interface Limits { int MAX = 9; int MIN = 1; }
                // Codes.java
                package p;
                enum Codes { OK, NG }
                // Forms.java
                package p;
                interface Forms { record Order(int id) {} interface Deep { int VALUE = 1; } }
                // q/A.java
                package q;
                import static p.Limits.MAX;
                import static p.Codes.*;
                import p.Forms;
                class A {
                  int max() { return MAX; }
                  int min() { int MIN = 0; return MIN; }
                  Object code() { return OK; }
                  Object nested() { return new Forms.Order(1); }
                  int deep() { return Forms.Deep.VALUE; }
                  int qualified() { return p.Forms.Deep.VALUE; }
                }
                """))
                .containsExactly(
                        "Codes.java q.A#code()",
                        "Forms.java q.A#deep()",
                        "Forms.java q.A#nested()",
                        "Forms.java q.A#qualified()",
                        "Limits.java q.A#max()");
    }

    @Test
    void メソッドの外に書いた名前は_その型のメソッドか_その型を使うところが使う() throws Exception {
        assertThat(uses("""
                // Kind.java
                package p;
                enum Kind { A }
                // Line.java
                package p;
                record Line(Kind kind) {}
                // Order.java
                package p;
                record Order(java.util.List<Line> lines, Order parent) {}
                // Store.java
                package p;
                interface Store extends java.util.function.Supplier<Kind> {}
                // Service.java
                package p;
                class Service {
                  private Store store;
                  record Inner(Kind kind) {}
                  Service(Store store) {}
                  void a() {}
                  void b() { new Inner(null); }
                }
                // Controller.java
                package p;
                class Controller {
                  private Service service;
                  void call() {}
                  void order(Order order) {}
                }
                """))
                .containsExactly(
                        "Kind.java Controller#order(Order)",
                        "Kind.java Service#<init>(Store)",
                        "Kind.java Service#a()",
                        "Kind.java Service#b()",
                        "Line.java Controller#order(Order)",
                        "Order.java Controller#order(Order)",
                        "Store.java Service#<init>(Store)",
                        "Store.java Service#a()",
                        "Store.java Service#b()");
    }

    @Test
    void 使うところのない型と_メソッドのあるファイルは集めない() throws Exception {
        assertThat(uses("""
                // Unused.java
                package p;
                record Unused(Unused self) {}
                // Constants.java
                package p;
                class Constants { static final int MAX = 1; private Constants() {} }
                // package-info.java
                package p;
                // A.java
                package p;
                class A { int max() { return Constants.MAX; } }
                """)).isEmpty();
    }
}
