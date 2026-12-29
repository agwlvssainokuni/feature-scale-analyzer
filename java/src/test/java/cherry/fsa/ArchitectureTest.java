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

package cherry.fsa;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/** 計測する対象を動かさず、外と通信しないことなど、コードの全体で守る決まり。 */
class ArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("cherry.fsa");

    @Test
    void 外と通信しない() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "java.net..", "javax.net..", "java.rmi..", "java.nio.channels..", "com.sun.net..")
                .check(CLASSES);
    }

    @Test
    void 別のプロセスやスクリプトを動かさない() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .haveFullyQualifiedName("java.lang.ProcessBuilder")
                .orShould()
                .dependOnClassesThat()
                .haveFullyQualifiedName("java.lang.Runtime")
                .orShould()
                .dependOnClassesThat()
                .resideInAnyPackage("javax.script..", "javax.tools..")
                .check(CLASSES);
    }

    /** 型の解決は、呼び出しのグラフを作るときだけに使う。ほかの結果は依存 JAR の有無で変わらない。 */
    @Test
    void 型の解決の部品はgraphだけが使う() {
        noClasses()
                .that()
                .resideOutsideOfPackage("cherry.fsa.graph..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("com.github.javaparser.symbolsolver..", "com.github.javaparser.resolution..")
                .check(CLASSES);
    }

    /** report は中間データだけからやり直すので、按分と出力は構文木に触れない。 */
    @Test
    void 按分と出力は構文木を使わない() {
        noClasses()
                .that()
                .resideInAnyPackage(
                        "cherry.fsa.core..",
                        "cherry.fsa.data..",
                        "cherry.fsa.allocate..",
                        "cherry.fsa.run..",
                        "cherry.fsa.report..",
                        "cherry.fsa.json..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "com.github.javaparser..", "cherry.fsa.measure..", "cherry.fsa.graph..", "cherry.fsa.reach..")
                .check(CLASSES);
    }

    @Test
    void パッケージは循環しない() {
        slices().matching("cherry.fsa.(*)..").should().beFreeOfCycles().check(CLASSES);
    }
}
