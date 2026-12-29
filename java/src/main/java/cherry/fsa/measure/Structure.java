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

import cherry.fsa.core.Diagnostic;
import cherry.fsa.data.FileMeasure;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import java.util.List;
import java.util.Map;

/**
 * 構造の解析の結果。
 *
 * @param files ファイルごとの計測（相対パスの順）
 * @param methods メソッド（シグネチャの順）
 * @param types 型（FQCN の順）
 * @param syntaxTrees 相対パスごとの構文木（構文解析できたファイルだけ）
 * @param methodByNode 構文木の宣言からメソッドを引く表（同じ節かどうかで引く）
 * @param typeByNode 構文木の宣言から型を引く表（同じ節かどうかで引く）
 */
public record Structure(
        List<FileMeasure> files,
        List<MethodUnit> methods,
        List<TypeUnit> types,
        List<Diagnostic> diagnostics,
        Map<String, CompilationUnit> syntaxTrees,
        Map<Node, MethodUnit> methodByNode,
        Map<Node, TypeUnit> typeByNode,
        TypeNames typeNames) {

    public long unparsedFileCount() {
        return files.stream().filter(file -> !file.isParsed()).count();
    }
}
