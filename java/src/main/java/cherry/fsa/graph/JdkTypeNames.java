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

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/** 実行中の JDK の型の名前か。ツール自身のクラスパスにある型を、解析対象の型と取り違えないために使う。 */
final class JdkTypeNames implements Predicate<String> {

    private final Set<String> packages = new HashSet<>();
    private final Set<String> modules = new HashSet<>();

    JdkTypeNames() {
        for (Module module : ModuleLayer.boot().modules()) {
            String name = module.getName();
            if (name.startsWith("java.") || name.startsWith("jdk.")) {
                modules.add(name);
                packages.addAll(module.getPackages());
            }
        }
    }

    @Override
    public boolean test(String name) {
        // 入れ子の型も . 区切りで来るので、末尾を 1 つずつ削って確かめる
        for (int dot = name.lastIndexOf('.'); dot > 0; dot = name.lastIndexOf('.', dot - 1)) {
            if (packages.contains(name.substring(0, dot))) {
                return true;
            }
        }
        return modules.contains(name);
    }
}
