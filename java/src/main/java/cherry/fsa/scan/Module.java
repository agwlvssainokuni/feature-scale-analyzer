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

package cherry.fsa.scan;

import java.util.Comparator;
import java.util.List;

/**
 * ビルド定義から見つけたモジュール。
 *
 * @param path 対象ルートからの相対パス（{@code /} 区切り）。ルートは {@value #ROOT}
 * @param excluded 指定によって計測の対象から外したか
 */
public record Module(String path, boolean excluded) {

    public static final String ROOT = ".";

    /** 自分か、自分の下の入れ子のモジュールか。 */
    static boolean contains(String outer, String inner) {
        return outer.equals(ROOT) || inner.equals(outer) || inner.startsWith(outer + "/");
    }

    /** ファイルかディレクトリを含む、最も深いモジュール。 */
    static Module ownerOf(String relativePath, List<Module> modules) {
        return modules.stream()
                .filter(module -> contains(module.path, relativePath))
                .max(Comparator.comparingInt(module -> module.path.equals(ROOT) ? 0 : module.path.length()))
                .orElseThrow();
    }
}
