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

package cherry.fsa.allocate;

import static org.assertj.core.api.Assertions.assertThat;

import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Bucket;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.ImplicitRole;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ReachKind;
import cherry.fsa.core.ShareKind;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.TypeUse;
import cherry.fsa.input.PlatformRule;
import cherry.fsa.input.PlatformRule.MatchBy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AllocatorTest {

    private final List<String> featureIds = new ArrayList<>(List.of("A", "B"));
    private final List<FileMeasure> files = new ArrayList<>();
    private final List<MethodRecord> methods = new ArrayList<>();
    private final List<TypeRecord> types = new ArrayList<>(List.of(type("Marked.java", "p.Marked", "x.Common")));
    private final List<TypeUse> typeUses = new ArrayList<>();
    private final List<Reach> reaches = new ArrayList<>();
    private final List<PlatformRule> rules = new ArrayList<>();

    private static LineCounts lines(int code, int comment, int blank) {
        return new LineCounts(code, comment, blank);
    }

    private void file(String path, LineCounts outside, LineCounts unattributed) {
        LineCounts inMethod = methods.stream()
                .filter(m -> m.relativePath().equals(path))
                .map(MethodRecord::inMethod)
                .reduce(LineCounts.ZERO, LineCounts::plus);
        files.add(new FileMeasure(
                path, ".", null, inMethod.plus(outside).plus(unattributed), inMethod, outside, unattributed));
    }

    private void method(String path, String signature, LineCounts inMethod) {
        methods.add(new MethodRecord(
                MethodSignature.parse(signature), path, 1, 1, ImplicitRole.NORMAL, inMethod, List.of()));
    }

    private static TypeRecord type(String path, String fqcn, String... annotations) {
        return new TypeRecord(fqcn, path, List.of(annotations), List.of(), false, false);
    }

    private void use(String path, String signature) {
        typeUses.add(new TypeUse(path, MethodSignature.parse(signature)));
    }

    private void reach(String feature, String signature, ReachKind kind, int callCount) {
        MethodSignature method = MethodSignature.parse(signature);
        reaches.add(new Reach(feature, method, kind, callCount, List.of(method)));
    }

    private void rule(String id, MatchBy matchBy, String pattern) {
        rules.add(new PlatformRule(id, matchBy, pattern, 0));
    }

    private Allocation allocate(AllocationMode mode) {
        return Allocator.allocate(new AllocationInput(
                mode, featureIds, files, types, methods, typeUses, reaches, rules));
    }

    private static String text(LineAmounts amounts) {
        return amounts.code() + " " + amounts.comment() + " " + amounts.blank();
    }

    private static String size(Allocation allocation, String feature) {
        return allocation.features().stream()
                .filter(f -> f.featureId().equals(feature))
                .map(f -> text(f.total()))
                .findFirst()
                .orElseThrow();
    }

    private static String size(Allocation allocation, Bucket bucket) {
        return text(allocation.buckets().get(bucket));
    }

    @Nested
    class 分け方 {

        private void calc() {
            method("Calc.java", "p.Calc#add()", lines(3, 1, 1));
            method("Calc.java", "p.Calc#legacySum()", lines(7, 1, 1));
            file("Calc.java", lines(6, 1, 2), lines(0, 1, 0));
        }

        @Test
        void 到達した機能で等しく分け_メソッドの外の行も同じ比で分ける() {
            calc();
            reach("A", "p.Calc#add()", ReachKind.DIRECT, 2);
            reach("B", "p.Calc#add()", ReachKind.DIRECT, 1);
            Allocation allocation = allocate(AllocationMode.EQUAL_REACH);
            assertThat(size(allocation, "A")).isEqualTo("12/5 3/4 1");
            assertThat(size(allocation, "B")).isEqualTo("12/5 3/4 1");
            assertThat(size(allocation, Bucket.UNREACHED)).isEqualTo("56/5 3/2 2");
            assertThat(size(allocation, Bucket.UNATTRIBUTED)).isEqualTo("0 1 0");
            assertThat(allocation.reconciliation().grandTotal()).isEqualTo(lines(16, 4, 4));
            assertThat(allocation.reconciliation().isOk()).isTrue();
            assertThat(allocation.shares())
                    .extracting(s -> s.featureId() + " " + s.bucket() + " " + s.signature() + " " + s.kind() + " "
                            + s.scope() + " " + s.amounts().code())
                    .containsExactly(
                            "A null null ALLOCATED OUTSIDE_METHOD 9/10",
                            "A null p.Calc#add() ALLOCATED IN_METHOD 3/2",
                            "B null null ALLOCATED OUTSIDE_METHOD 9/10",
                            "B null p.Calc#add() ALLOCATED IN_METHOD 3/2",
                            "null UNREACHED null null OUTSIDE_METHOD 21/5",
                            "null UNREACHED p.Calc#legacySum() null IN_METHOD 7",
                            "null UNATTRIBUTED null null UNATTRIBUTED 0");
        }

        @Test
        void 呼び出し回数の比で分ける() {
            method("Calc.java", "p.Calc#add()", lines(3, 0, 0));
            method("Calc.java", "p.Calc#start()", lines(4, 0, 0));
            method("Calc.java", "p.Calc#zero()", lines(2, 0, 0));
            file("Calc.java", LineCounts.ZERO, LineCounts.ZERO);
            reach("A", "p.Calc#add()", ReachKind.DIRECT, 2);
            reach("B", "p.Calc#add()", ReachKind.DIRECT, 1);
            reach("A", "p.Calc#start()", ReachKind.ENTRY_POINT, 0);
            reach("B", "p.Calc#start()", ReachKind.IMPLICIT_CLASS_FALLBACK, 2);
            reach("A", "p.Calc#zero()", ReachKind.DIRECT, 0);
            reach("B", "p.Calc#zero()", ReachKind.DIRECT, 0);
            Allocation allocation = allocate(AllocationMode.CALL_COUNT);
            assertThat(size(allocation, "A")).isEqualTo("4 0 0");
            assertThat(size(allocation, "B")).isEqualTo("5 0 0");
            assertThat(allocation.diagnostics()).singleElement().satisfies(d -> {
                assertThat(d.kind()).isEqualTo(DiagnosticKind.EQUAL_SPLIT_FALLBACK);
                assertThat(d.message())
                        .isEqualTo("call-count weights of p.Calc#zero() sum to zero; split equally among 2 features");
            });
            FeatureSize b = allocation.features().getLast();
            assertThat(b.byKind().get(ShareKind.IMPLICIT).code()).hasToString("3");
            assertThat(b.byKind().get(ShareKind.ALLOCATED).code()).hasToString("2");
            assertThat(b.byKind().get(ShareKind.DIRECT).isZero()).isTrue();
            assertThat(b.reachedMethodCount()).isEqualTo(3);
        }

        @Test
        void メソッドのないファイルは_使うメソッドに到達した機能で等分する() {
            for (String path : List.of("Status.java", "Unused.java", "Dead.java")) {
                file(path, lines(4, 2, 1), lines(0, 1, 0));
            }
            use("Status.java", "p.A#a()");
            use("Status.java", "p.A#b()");
            use("Status.java", "p.A#dead()");
            use("Dead.java", "p.A#dead()");
            reach("A", "p.A#a()", ReachKind.DIRECT, 9);
            reach("A", "p.A#b()", ReachKind.DIRECT, 1);
            reach("B", "p.A#b()", ReachKind.IMPLICIT_CLASS_FALLBACK, 0);
            for (AllocationMode mode : AllocationMode.values()) {
                Allocation allocation = allocate(mode);
                assertThat(size(allocation, "A")).isEqualTo("2 1 1/2");
                assertThat(size(allocation, "B")).isEqualTo("2 1 1/2");
                assertThat(size(allocation, Bucket.UNREACHED)).isEqualTo("8 4 2");
                assertThat(size(allocation, Bucket.UNATTRIBUTED)).isEqualTo("0 3 0");
                assertThat(allocation.features().getFirst().byKind().get(ShareKind.IMPLICIT).code()).hasToString("2");
                assertThat(allocation.reconciliation().isOk()).isTrue();
            }
        }

        @Test
        void メソッドにない種類の行はcodeの比で分け_使う機能のないファイルは未到達にする() {
            method("A.java", "p.A#a()", lines(3, 0, 0));
            method("A.java", "p.A#b()", lines(1, 0, 0));
            file("A.java", lines(0, 8, 2), LineCounts.ZERO);
            file("Constants.java", lines(5, 1, 0), LineCounts.ZERO);
            reach("A", "p.A#a()", ReachKind.DIRECT, 1);
            Allocation allocation = allocate(AllocationMode.EQUAL_REACH);
            assertThat(size(allocation, "A")).isEqualTo("3 6 3/2");
            assertThat(size(allocation, Bucket.UNREACHED)).isEqualTo("6 3 1/2");
            assertThat(size(allocation, "B")).isEqualTo("0 0 0");
        }
    }

    @Nested
    class 基盤 {

        @Test
        void ファイルの規則を先に見て_次にメソッドの規則を書いた順に見る() {
            method("Util.java", "p.Util#a()", lines(2, 0, 0));
            method("Util.java", "p.Util$In#b()", lines(6, 0, 0));
            file("Util.java", lines(4, 0, 0), LineCounts.ZERO);
            method("gen/G.java", "p.Util#g()", lines(1, 0, 0));
            file("gen/G.java", lines(1, 1, 0), lines(0, 1, 0));
            rule("m", MatchBy.SIGNATURE, "p.Util$In#b");
            rule("c", MatchBy.FQCN, "p.Util");
            rule("f", MatchBy.GLOB, "gen/**");
            rule("unused", MatchBy.PACKAGE, "q");
            reach("A", "p.Util#a()", ReachKind.DIRECT, 1);
            Allocation allocation = allocate(AllocationMode.EQUAL_REACH);
            assertThat(allocation.platformByRule().keySet()).containsExactly("c", "f", "m", "unused");
            assertThat(allocation.platformByRule().values()).extracting(AllocatorTest::text)
                    .containsExactly("3 0 0", "2 2 0", "9 0 0", "0 0 0");
            assertThat(size(allocation, "A")).isEqualTo("0 0 0");
            assertThat(allocation.features().getFirst().reachedMethodCount()).isEqualTo(1);
        }

        @Test
        void 型の当て方() {
            List<String> names = List.of(
                    "p.Marked#a()",
                    "p.Marked$In#a()",
                    "p.sub.ShopUtil#a()",
                    "p.Shop$MyUtil#a()",
                    "pp.Other#a()",
                    "p.sub.ShopUtil@x/a.b/ShopUtil.java:3#a()");
            names.forEach(name -> method("F.java", name, lines(1, 0, 0)));
            file("F.java", LineCounts.ZERO, LineCounts.ZERO);
            assertThat(matching(MatchBy.ANNOTATION, "x.Common")).isEqualTo("p.Marked");
            assertThat(matching(MatchBy.SUFFIX, "Util")).isEqualTo("p.Shop$MyUtil p.sub.ShopUtil p.sub.ShopUtil@x/a.b/ShopUtil.java:3");
            assertThat(matching(MatchBy.PACKAGE, "p.sub")).isEqualTo("p.sub.ShopUtil p.sub.ShopUtil@x/a.b/ShopUtil.java:3");
            assertThat(matching(MatchBy.FQCN, "p.Marked")).isEqualTo("p.Marked p.Marked$In");
        }

        @Test
        void メソッドのないファイルは_最上位の型がクラスの規則に当てはまれば基盤にする() {
            types.add(type("Status.java", "p.common.Status"));
            types.add(type("Forms.java", "p.Forms"));
            types.add(type("Forms.java", "p.Forms$Status"));
            for (String path : List.of("Status.java", "Forms.java")) {
                file(path, lines(4, 0, 0), lines(0, 1, 0));
                use(path, "p.A#a()");
            }
            reach("A", "p.A#a()", ReachKind.DIRECT, 1);
            rule("m", MatchBy.SIGNATURE, "p.common.Status#a");
            rule("late", MatchBy.SUFFIX, "Status");
            rule("later", MatchBy.PACKAGE, "p.common");
            Allocation allocation = allocate(AllocationMode.EQUAL_REACH);
            assertThat(allocation.platformByRule().values()).extracting(AllocatorTest::text)
                    .containsExactly("4 0 0", "0 0 0", "0 0 0");
            assertThat(size(allocation, "A")).isEqualTo("4 0 0");
            assertThat(size(allocation, Bucket.UNATTRIBUTED)).isEqualTo("0 2 0");
        }

        private String matching(MatchBy matchBy, String pattern) {
            rules.clear();
            rule("r", matchBy, pattern);
            return String.join(
                    " ",
                    allocate(AllocationMode.EQUAL_REACH).shares().stream()
                            .filter(s -> s.bucket() == Bucket.PLATFORM)
                            .map(s -> s.signature().declaringType())
                            .sorted()
                            .toList());
        }
    }

    @Test
    void 解析できないファイルは_基盤のファイルでなければUNPARSEDに入れる() {
        for (String path : List.of("Bad.java", "gen/Bad.java")) {
            files.add(new FileMeasure(
                    path, ".", "broken", lines(9, 1, 1), LineCounts.ZERO, LineCounts.ZERO, LineCounts.ZERO));
        }
        rule("f", MatchBy.GLOB, "gen/**");
        Allocation allocation = allocate(AllocationMode.EQUAL_REACH);
        assertThat(size(allocation, Bucket.UNPARSED)).isEqualTo("9 1 1");
        assertThat(size(allocation, Bucket.PLATFORM)).isEqualTo("9 1 1");
    }

    @Test
    void 行がどこにも入らなければ整合はNGになる() {
        files.add(new FileMeasure("X.java", ".", null, lines(5, 0, 0), LineCounts.ZERO, lines(4, 0, 0), LineCounts.ZERO));
        Reconciliation reconciliation = allocate(AllocationMode.EQUAL_REACH).reconciliation();
        assertThat(reconciliation.status()).isEqualTo("NG");
        assertThat(text(reconciliation.difference())).isEqualTo("1 0 0");
    }

    @Test
    void 丸めた値の合計が全体と違えば注記する() {
        featureIds.add("C");
        method("A.java", "p.A#a()", lines(1, 2, 3));
        file("A.java", LineCounts.ZERO, LineCounts.ZERO);
        featureIds.forEach(id -> reach(id, "p.A#a()", ReachKind.DIRECT, 1));
        Reconciliation reconciliation = allocate(AllocationMode.EQUAL_REACH).reconciliation();
        assertThat(reconciliation.isOk()).isTrue();
        assertThat(reconciliation.roundingNotes())
                .extracting(note -> note.lineClass() + " " + note.displayedSum() + " " + note.total() + " " + note.difference())
                .containsExactly("CODE 0.99 1 0.01", "COMMENT 2.01 2 -0.01");
    }

    @Test
    void どんな入力でも行は過不足なく入り_入力の並びに左右されない() {
        Random random = new Random(42);
        featureIds.addAll(List.of("C", "D", "E", "F", "G"));
        rule("late", MatchBy.SUFFIX, "3");
        rule("file", MatchBy.GLOB, "F1?.java");
        for (int f = 0; f < 60; f++) {
            String path = "F" + f + ".java";
            for (int m = random.nextInt(6); m > 0; m--) {
                String signature = "p.T" + random.nextInt(9) + "$" + f + "#m" + m + "()";
                method(path, signature, lines(random.nextInt(20), random.nextInt(3), random.nextInt(4)));
                for (String feature : featureIds) {
                    if (random.nextInt(3) == 0) {
                        reach(feature, signature, ReachKind.values()[random.nextInt(3)], random.nextInt(5));
                    }
                }
            }
            file(path, lines(random.nextInt(9), random.nextInt(9), random.nextInt(9)), lines(0, random.nextInt(2), 0));
            types.add(type(path, "p.F" + f));
            methods.stream().skip(random.nextInt(methods.size() + 1)).limit(2).forEach(m -> use(path, m.signature().text()));
        }
        for (AllocationMode mode : AllocationMode.values()) {
            Allocation expected = allocate(mode);
            assertThat(expected.reconciliation().isOk()).isTrue();
            LineAmounts.Sum shares = new LineAmounts.Sum();
            expected.shares().forEach(share -> shares.add(share.amounts()));
            assertThat(shares.total()).isEqualTo(LineAmounts.of(expected.reconciliation().grandTotal()));
            for (List<?> list : Arrays.asList(featureIds, files, types, methods, typeUses, reaches)) {
                Collections.shuffle(list, random);
            }
            assertThat(allocate(mode)).usingRecursiveComparison().isEqualTo(expected);
        }
    }
}
