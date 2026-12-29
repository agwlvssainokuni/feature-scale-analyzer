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

import cherry.fsa.core.Glob;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.input.PlatformRule;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** 基盤コード定義の規則の当てはめ。ファイル単位の規則を先に、同じ単位の中では書いた順に見る。 */
final class PlatformMatcher {

    private record Rule<T>(String id, Predicate<T> condition) {}

    private final List<Rule<String>> fileRules = new ArrayList<>();
    /** クラス単位の規則。型の FQCN に当てはめる。 */
    private final List<Rule<String>> typeRules = new ArrayList<>();
    /** クラス単位とメソッド単位の規則。 */
    private final List<Rule<MethodSignature>> methodRules = new ArrayList<>();
    private final Map<String, List<String>> annotationsByType = new HashMap<>();

    PlatformMatcher(List<PlatformRule> rules, List<TypeRecord> types) {
        types.forEach(type -> annotationsByType.putIfAbsent(type.fqcn(), type.annotations()));
        for (PlatformRule rule : rules) {
            switch (rule.matchBy()) {
                case GLOB -> fileRules.add(new Rule<>(rule.ruleId(), Glob.parse(rule.pattern())::matches));
                case SIGNATURE -> {
                    MethodSelector selector = rule.selector();
                    methodRules.add(new Rule<>(rule.ruleId(), selector::matches));
                }
                case FQCN, PACKAGE, SUFFIX, ANNOTATION -> {
                    Predicate<String> condition = typeCondition(rule);
                    typeRules.add(new Rule<>(rule.ruleId(), condition));
                    methodRules.add(new Rule<>(rule.ruleId(), method -> condition.test(method.declaringType())));
                }
            }
        }
    }

    private Predicate<String> typeCondition(PlatformRule rule) {
        String pattern = rule.pattern();
        return switch (rule.matchBy()) {
            case FQCN -> type -> isSameOrInside(writtenName(type), pattern, '$');
            case PACKAGE -> type -> isSameOrInside(packageOf(writtenName(type)), pattern, '.');
            case SUFFIX -> type -> simpleName(writtenName(type)).endsWith(pattern);
            case ANNOTATION -> type -> annotationsByType.getOrDefault(type, List.of()).contains(pattern);
            case GLOB, SIGNATURE -> throw new IllegalArgumentException(rule.ruleId());
        };
    }

    /** 型の、ソースに書かれた名前。重なりを区別するために付けた場所を除く。 */
    private static String writtenName(String type) {
        int at = type.indexOf('@');
        return at < 0 ? type : type.substring(0, at);
    }

    private static boolean isSameOrInside(String name, String pattern, char separator) {
        return name.equals(pattern) || name.startsWith(pattern + separator);
    }

    private static String packageOf(String type) {
        return type.substring(0, Math.max(type.lastIndexOf('.'), 0));
    }

    private static String simpleName(String type) {
        return type.substring(Math.max(type.lastIndexOf('.'), type.lastIndexOf('$')) + 1);
    }

    /** ファイル全体に当てはまる規則の id。なければ null。 */
    String ruleForFile(String relativePath) {
        return firstMatch(fileRules, relativePath);
    }

    /** 最上位の型のどれかに当てはまる規則の id。なければ null。 */
    String ruleForTopLevelTypes(List<TypeRecord> types) {
        List<String> topLevel = types.stream()
                .map(TypeRecord::fqcn)
                .filter(type -> writtenName(type).indexOf('$') < 0)
                .toList();
        for (Rule<String> rule : typeRules) {
            if (topLevel.stream().anyMatch(rule.condition())) {
                return rule.id();
            }
        }
        return null;
    }

    /** メソッドに当てはまる規則の id。なければ null。 */
    String ruleForMethod(MethodSignature method) {
        return firstMatch(methodRules, method);
    }

    private static <T> String firstMatch(List<Rule<T>> rules, T value) {
        for (Rule<T> rule : rules) {
            if (rule.condition().test(value)) {
                return rule.id();
            }
        }
        return null;
    }
}
