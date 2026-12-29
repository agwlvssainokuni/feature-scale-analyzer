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

import cherry.fsa.allocate.Reconciliation.RoundingNote;
import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Bucket;
import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.Fraction;
import cherry.fsa.core.InternalException;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.LineClass;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.LineScope;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ReachKind;
import cherry.fsa.core.ShareKind;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.TypeUse;
import cherry.fsa.input.PlatformRule;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * すべての行を、機能か 4 つの枠のどれかへちょうど 1 度だけ入れる。
 *
 * <p>値は分数のまま計算する。どの規則も「入れる前の行数の合計」と「入れた先の合計」が等しくなるように決めてあるので、
 * 全体の行数と行き先の合計は正確に一致する。
 */
public final class Allocator {

    /** 行の行き先。機能か枠のどちらか 1 つだけを持つ。PLATFORM は規則ごとに分ける。 */
    private record Target(String featureId, Bucket bucket, String ruleId) {
        static final Target UNREACHED = new Target(null, Bucket.UNREACHED, null);
        static final Target UNATTRIBUTED = new Target(null, Bucket.UNATTRIBUTED, null);
        static final Target UNPARSED = new Target(null, Bucket.UNPARSED, null);

        static Target feature(String featureId) {
            return new Target(featureId, null, null);
        }

        static Target platform(String ruleId) {
            return new Target(null, Bucket.PLATFORM, ruleId);
        }
    }

    private static final class FeatureSum {
        private final LineAmounts.Sum total = new LineAmounts.Sum();
        private final Map<ShareKind, LineAmounts.Sum> byKind = sums(ShareKind.class);
        private int reachedMethodCount;
    }

    private final AllocationInput input;
    private final PlatformMatcher platform;
    private final Map<String, List<TypeRecord>> typesByFile;
    private final Map<String, List<TypeUse>> usesByFile;
    private final Map<String, List<MethodRecord>> methodsByFile;
    private final Map<MethodSignature, List<Reach>> reachesByMethod = new HashMap<>();

    private final List<Share> shares = new ArrayList<>();
    private final Map<String, FeatureSum> features = new TreeMap<>();
    private final Map<Bucket, LineAmounts.Sum> buckets = sums(Bucket.class);
    private final Map<String, LineAmounts.Sum> platformByRule = new TreeMap<>();
    private final List<Diagnostic> diagnostics = new ArrayList<>();

    private Allocator(AllocationInput input) {
        this.input = input;
        this.platform = new PlatformMatcher(input.rules(), input.types());
        this.typesByFile = byFile(input.types(), TypeRecord::relativePath);
        this.usesByFile = byFile(input.typeUses(), TypeUse::relativePath);
        this.methodsByFile = byFile(input.methods(), MethodRecord::relativePath);
        input.featureIds().forEach(id -> features.put(id, new FeatureSum()));
        input.rules().stream()
                .map(PlatformRule::ruleId)
                .forEach(id -> platformByRule.put(id, new LineAmounts.Sum()));
        for (Reach reach : input.reaches()) {
            FeatureSum feature = features.get(reach.featureId());
            if (feature == null) {
                throw new InternalException("reach of unknown feature: " + reach.featureId());
            }
            feature.reachedMethodCount++;
            reachesByMethod
                    .computeIfAbsent(reach.signature(), key -> new ArrayList<>())
                    .add(reach);
        }
    }

    private static <T> Map<String, List<T>> byFile(List<T> items, Function<T, String> path) {
        return items.stream().collect(Collectors.groupingBy(path));
    }

    private static <K extends Enum<K>> Map<K, LineAmounts.Sum> sums(Class<K> type) {
        Map<K, LineAmounts.Sum> sums = new EnumMap<>(type);
        for (K key : type.getEnumConstants()) {
            sums.put(key, new LineAmounts.Sum());
        }
        return sums;
    }

    public static Allocation allocate(AllocationInput input) {
        Allocator allocator = new Allocator(input);
        input.files().stream()
                .sorted(Comparator.comparing(FileMeasure::relativePath))
                .forEach(allocator::allocateFile);
        return allocator.result();
    }

    private void allocateFile(FileMeasure file) {
        String path = file.relativePath();
        String rule = platform.ruleForFile(path);
        if (rule != null) {
            add(Target.platform(rule), null, path, null, LineAmounts.of(file.totals()), LineScope.WHOLE_FILE);
            return;
        }
        if (!file.isParsed()) {
            add(Target.UNPARSED, null, path, null, LineAmounts.of(file.totals()), LineScope.WHOLE_FILE);
            return;
        }
        Map<Target, LineAmounts.Sum> inMethodByTarget = new LinkedHashMap<>();
        LineCounts inMethod = LineCounts.ZERO;
        List<MethodRecord> methods = methodsByFile.getOrDefault(path, List.of()).stream()
                .sorted(Comparator.comparing(MethodRecord::signature))
                .toList();
        for (MethodRecord method : methods) {
            allocateMethod(method, inMethodByTarget);
            inMethod = inMethod.plus(method.inMethod());
        }
        if (methods.isEmpty()) {
            allocateFileWithoutMethods(file);
        } else {
            allocateOutsideMethod(file, inMethodByTarget, inMethod);
        }
        add(
                Target.UNATTRIBUTED,
                null,
                path,
                null,
                LineAmounts.of(file.unattributed()),
                LineScope.UNATTRIBUTED);
    }

    private void allocateMethod(MethodRecord method, Map<Target, LineAmounts.Sum> inMethodByTarget) {
        LineAmounts lines = LineAmounts.of(method.inMethod());
        Map<Target, LineAmounts> amounts = new LinkedHashMap<>();
        Map<Target, ShareKind> kinds = new HashMap<>();
        String rule = platform.ruleForMethod(method.signature());
        List<Reach> reaches = reachesByMethod.getOrDefault(method.signature(), List.of());
        if (rule != null) {
            amounts.put(Target.platform(rule), lines);
        } else if (reaches.isEmpty()) {
            amounts.put(Target.UNREACHED, lines);
        } else {
            List<Long> weights = weights(method, reaches);
            long sum = weights.stream().mapToLong(Long::longValue).sum();
            for (int i = 0; i < reaches.size(); i++) {
                Reach reach = reaches.get(i);
                Target target = Target.feature(reach.featureId());
                amounts.put(target, lines.times(Fraction.of(weights.get(i), sum)));
                kinds.put(target, shareKind(reach, reaches.size()));
            }
        }
        amounts.forEach((target, amount) -> {
            add(target, method.signature(), method.relativePath(), kinds.get(target), amount, LineScope.IN_METHOD);
            inMethodByTarget
                    .computeIfAbsent(target, key -> new LineAmounts.Sum())
                    .add(amount);
        });
    }

    private static ShareKind shareKind(Reach reach, int featureCount) {
        if (reach.kind() == ReachKind.IMPLICIT_CLASS_FALLBACK) {
            return ShareKind.IMPLICIT;
        }
        return featureCount == 1 ? ShareKind.DIRECT : ShareKind.ALLOCATED;
    }

    private List<Long> weights(MethodRecord method, List<Reach> reaches) {
        List<Long> equal = Collections.nCopies(reaches.size(), 1L);
        if (input.mode() == AllocationMode.EQUAL_REACH) {
            return equal;
        }
        // 起点と暗黙の紐づけには、機能の中の呼び出し元がなくてもよい。1 を足して重みが 0 にならないようにする
        List<Long> weights = reaches.stream()
                .map(reach -> reach.callCount() + (reach.kind() == ReachKind.DIRECT ? 0L : 1L))
                .toList();
        if (weights.stream().allMatch(weight -> weight == 0)) {
            diagnostics.add(Diagnostic.info(
                    DiagnosticKind.EQUAL_SPLIT_FALLBACK,
                    method.relativePath(),
                    null,
                    "call-count weights of "
                            + DisplayText.quote(method.signature().text())
                            + " sum to zero; split equally among " + reaches.size() + " features"));
            return equal;
        }
        return weights;
    }

    /**
     * メソッドが 1 つもないファイルの行を、その型を使う機能で等分する。
     *
     * <p>呼び出しで届く行ではないので、按分の方式によらない。使う機能がなければ、未到達にする。
     */
    private void allocateFileWithoutMethods(FileMeasure file) {
        String path = file.relativePath();
        LineAmounts lines = LineAmounts.of(file.outsideMethod());
        String rule = platform.ruleForTopLevelTypes(typesByFile.getOrDefault(path, List.of()));
        Set<String> users = usesByFile.getOrDefault(path, List.of()).stream()
                .flatMap(use -> reachesByMethod.getOrDefault(use.user(), List.of()).stream())
                .map(Reach::featureId)
                .collect(Collectors.toCollection(TreeSet::new));
        if (rule != null) {
            add(Target.platform(rule), null, path, null, lines, LineScope.OUTSIDE_METHOD);
        } else if (users.isEmpty()) {
            add(Target.UNREACHED, null, path, null, lines, LineScope.OUTSIDE_METHOD);
        } else {
            LineAmounts share = lines.times(Fraction.of(1, users.size()));
            users.forEach(id ->
                    add(Target.feature(id), null, path, ShareKind.IMPLICIT, share, LineScope.OUTSIDE_METHOD));
        }
    }

    /**
     * メソッドの外の行を、メソッドの行が入った先の比で分ける。
     *
     * <p>比は行の種類ごとに取る。その種類の行がメソッドになければ、code の比を使う。
     */
    private void allocateOutsideMethod(
            FileMeasure file, Map<Target, LineAmounts.Sum> inMethodByTarget, LineCounts inMethod) {
        Map<Target, LineAmounts> totals = new LinkedHashMap<>();
        inMethodByTarget.forEach((target, sum) -> totals.put(target, sum.total()));
        Map<Target, Map<LineClass, Fraction>> amounts = new LinkedHashMap<>();
        for (LineClass lineClass : LineClass.values()) {
            int outside = file.outsideMethod().get(lineClass);
            LineClass basis = inMethod.get(lineClass) > 0 ? lineClass : LineClass.CODE;
            if (outside == 0) {
                continue;
            }
            if (inMethod.get(basis) == 0) {
                put(amounts, Target.UNREACHED, lineClass, Fraction.of(outside));
                continue;
            }
            Fraction perLine = Fraction.of(outside, inMethod.get(basis));
            totals.forEach((target, total) ->
                    put(amounts, target, lineClass, total.get(basis).times(perLine)));
        }
        amounts.forEach((target, byClass) -> add(
                target,
                null,
                file.relativePath(),
                target.featureId() == null ? null : ShareKind.ALLOCATED,
                LineAmounts.byClass(lineClass -> byClass.getOrDefault(lineClass, Fraction.ZERO)),
                LineScope.OUTSIDE_METHOD));
    }

    private static void put(
            Map<Target, Map<LineClass, Fraction>> amounts, Target target, LineClass lineClass, Fraction amount) {
        amounts.computeIfAbsent(target, key -> new EnumMap<>(LineClass.class)).put(lineClass, amount);
    }

    private void add(
            Target target,
            MethodSignature signature,
            String relativePath,
            ShareKind kind,
            LineAmounts amounts,
            LineScope scope) {
        if (amounts.isZero()) {
            return;
        }
        shares.add(new Share(
                target.featureId(), target.bucket(), signature, relativePath, kind, target.ruleId(), amounts, scope));
        if (target.featureId() != null) {
            FeatureSum feature = features.get(target.featureId());
            feature.total.add(amounts);
            feature.byKind.get(kind).add(amounts);
        } else {
            buckets.get(target.bucket()).add(amounts);
        }
        if (target.ruleId() != null) {
            platformByRule.get(target.ruleId()).add(amounts);
        }
    }

    private Allocation result() {
        List<FeatureSize> sizes = features.entrySet().stream()
                .map(entry -> new FeatureSize(
                        entry.getKey(),
                        entry.getValue().total.total(),
                        totals(entry.getValue().byKind, new EnumMap<>(ShareKind.class)),
                        entry.getValue().reachedMethodCount))
                .toList();
        Map<Bucket, LineAmounts> bucketTotals = totals(buckets, new EnumMap<>(Bucket.class));
        return new Allocation(
                input.mode(),
                shares.stream().sorted(Share.ORDER).toList(),
                sizes,
                bucketTotals,
                totals(platformByRule, new LinkedHashMap<>()),
                reconcile(sizes, bucketTotals.values()),
                List.copyOf(diagnostics));
    }

    private static <K> Map<K, LineAmounts> totals(Map<K, LineAmounts.Sum> sums, Map<K, LineAmounts> totals) {
        sums.forEach((key, sum) -> totals.put(key, sum.total()));
        return Collections.unmodifiableMap(totals);
    }

    private Reconciliation reconcile(List<FeatureSize> sizes, Collection<LineAmounts> bucketTotals) {
        LineCounts grandTotal =
                input.files().stream().map(FileMeasure::totals).reduce(LineCounts.ZERO, LineCounts::plus);
        List<LineAmounts> targets = new ArrayList<>(bucketTotals);
        sizes.forEach(size -> targets.add(size.total()));
        LineAmounts.Sum sum = new LineAmounts.Sum();
        targets.forEach(sum::add);

        List<RoundingNote> notes = new ArrayList<>();
        for (LineClass lineClass : LineClass.values()) {
            BigDecimal displayed = targets.stream()
                    .map(target -> target.get(lineClass).rounded())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal difference = BigDecimal.valueOf(grandTotal.get(lineClass)).subtract(displayed);
            if (difference.signum() != 0) {
                notes.add(new RoundingNote(lineClass, displayed, grandTotal.get(lineClass), difference));
            }
        }
        LineAmounts total = sum.total();
        return new Reconciliation(grandTotal, total, LineAmounts.of(grandTotal).minus(total), List.copyOf(notes));
    }
}
