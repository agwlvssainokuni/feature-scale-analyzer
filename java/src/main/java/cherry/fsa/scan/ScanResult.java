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

import cherry.fsa.core.Diagnostic;
import java.util.List;

/**
 * 走査の結果。
 *
 * @param files 相対パスの辞書順
 * @param hasBuildDefinition 対象ルートに {@code pom.xml} か {@code settings.gradle(.kts)} があったか
 */
public record ScanResult(
        List<Module> modules, List<SourceFile> files, boolean hasBuildDefinition, List<Diagnostic> diagnostics) {

    /** 対象ルートを 1 つのモジュールとして扱ったか。 */
    public boolean isSingleModule() {
        return modules.size() == 1;
    }
}
