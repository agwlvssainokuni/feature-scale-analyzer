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

package cherry.fsa.suggest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cherry.fsa.graph.Graphs;
import cherry.fsa.input.EntrypointDefinition;
import cherry.fsa.input.EntrypointDefinitionReader;
import cherry.fsa.input.Problems;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CandidateFinderTest {

    private static final String WEB = """
            // p/C.java
            package p;
            import org.springframework.stereotype.Controller;
            import org.springframework.web.bind.annotation.*;
            """;

    private static List<String> find(String sources) throws Exception {
        return CandidateFinder.find(Graphs.structure(sources)).stream()
                .map(c -> c.kind() + " " + c.signature() + " " + c.featureId() + " " + c.description())
                .toList();
    }

    /** コントローラの中の 1 つのメソッドの説明。 */
    private static String describe(String typeMapping, String mapping) throws Exception {
        List<Candidate> found = CandidateFinder.find(
                Graphs.structure(WEB + "@RestController " + typeMapping + " class C {\n" + mapping + " void m() {}\n}\n"));
        assertThat(found).hasSize(1);
        return found.getFirst().description();
    }

    @Test
    void リクエストマッピングはコントローラの本体のあるメソッドだけを拾う() throws Exception {
        assertThat(find(WEB + """
                        @Controller class OrderController {
                            @GetMapping("/a") void list() {}
                            @PostMapping("/a") void list(String s) {}
                            void other() {}
                        }
                        @RestController abstract class Base { @GetMapping abstract void none(); }
                        class NotController { @GetMapping void m() {} }
                        """)).containsExactly(
                        "REQUEST_MAPPING p.OrderController#list() ORDER_CONTROLLER_LIST GET /a",
                        "REQUEST_MAPPING p.OrderController#list(java.lang.String) ORDER_CONTROLLER_LIST_2 POST /a");
    }

    @Test
    void 型とメソッドのパスをつなぐ() throws Exception {
        assertThat(describe("", "@GetMapping")).isEqualTo("GET /");
        assertThat(describe("@RequestMapping(\"orders/\")", "@GetMapping(\"/{id}\")")).isEqualTo("GET /orders/{id}");
        assertThat(describe("@RequestMapping(path = {\"/a\", \"/b\"})", "@PutMapping(value = \"c\")"))
                .isEqualTo("PUT /a/c");
        assertThat(describe("@RequestMapping(\"/a\")", "@DeleteMapping({})")).isEqualTo("DELETE /a");
    }

    @Test
    void 読めないパスと決まらないメソッドはアノテーションの名前で書く() throws Exception {
        assertThat(describe("", "@GetMapping(Paths.A)")).isEqualTo("@GetMapping");
        assertThat(describe("@RequestMapping(Paths.A)", "@GetMapping(\"/x\")")).isEqualTo("@GetMapping");
        assertThat(describe("", "@RequestMapping(\"/x\")")).isEqualTo("@RequestMapping /x");
        assertThat(describe("", "@RequestMapping(path = \"/x\", method = {RequestMethod.HEAD, RequestMethod.GET})"))
                .isEqualTo("HEAD /x");
    }

    @Test
    void ソースの合成アノテーションをたどる() throws Exception {
        assertThat(find(WEB + """
                        @Api class C { @Read void m() {} @Nightly void n() {} }
                        @RestController @RequestMapping("/api") @Loop @interface Api {}
                        @Loop @interface Loop {}
                        @GetMapping("/read") @interface Read {}
                        @Daily @interface Nightly {}
                        @org.springframework.scheduling.annotation.Scheduled @interface Daily {}
                        """)).containsExactly(
                        "REQUEST_MAPPING p.C#m() C_M GET /api/read", "SCHEDULED p.C#n() C_N @Nightly");
    }

    @Test
    void 起動時に動くrunは親の型をたどって見つける() throws Exception {
        assertThat(find("""
                        // p/A.java
                        package p;
                        import org.springframework.boot.*;
                        abstract class Base implements CommandLineRunner {}
                        class Child extends Base {
                            public void run(String... args) {}
                            public void run(int n) {}
                        }
                        class App implements ApplicationRunner { public void run(ApplicationArguments a) {} }
                        class Fake { public void run(String... args) {} }
                        class Stat implements CommandLineRunner { public static void run(String[] args) {} }
                        """)).containsExactly(
                        "RUNNER p.App#run(org.springframework.boot.ApplicationArguments) APP_RUN ApplicationRunner",
                        "RUNNER p.Child#run(java.lang.String[]) CHILD_RUN CommandLineRunner");
    }

    @Test
    void 仮の機能IDは64文字までで重ならない() {
        assertThat(FeatureIds.base("HTTPClient", "getV2Url")).isEqualTo("HTTP_CLIENT_GET_V2_URL");
        assertThat(FeatureIds.base("注文", "登録")).isEqualTo("FEATURE");
        assertThat(FeatureIds.assign(List.of("A", "A", "A_2", "A"))).containsExactly("A", "A_3", "A_2", "A_4");
        String longest = "A".repeat(64);
        assertThat(FeatureIds.assign(Collections.nCopies(2, longest)))
                .containsExactly(longest, "A".repeat(62) + "_2");
    }

    @Test
    void ひな形はそのまま定義として読める(@TempDir Path directory) throws Exception {
        List<Candidate> candidates =
                CandidateFinder.find(Graphs.structure(WEB + """
                        @RestController class C {
                            @GetMapping("/a: \\"b\\" # {x}") void m(java.util.Map<String, int[]> a) {}
                            @GetMapping("/%s") void n() {}
                        }
                        """.formatted("long/".repeat(40))));
        Path file = directory.resolve("e.yaml");
        Template.write(file, Template.render("0.0.0", candidates));

        Problems problems = new Problems(file);
        EntrypointDefinition definition = EntrypointDefinitionReader.read(file, problems);
        assertThat(problems.sorted()).isEmpty();
        assertThat(definition.features()).extracting(f -> f.featureId()).containsExactly("C_M", "C_N");
        assertThat(definition.features().getFirst().description()).isEqualTo("GET /a: \"b\" # {x}");
        assertThat(Files.readString(file))
                .startsWith("# fsa 0.0.0 が出力したエントリポイント定義のひな形です。\n")
                .contains("\n- featureId: \"C_M\"\n")
                .contains("\n  - method: \"p.C#m(java.util.Map)\"\n");
    }

    @Test
    void 既にあるファイルは上書きしない(@TempDir Path directory) throws Exception {
        Path file = Files.writeString(directory.resolve("e.yaml"), "keep");
        assertThatThrownBy(() -> Template.write(file, "x")).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(file).hasContent("keep");
        Path link = Files.createSymbolicLink(directory.resolve("link.yaml"), directory.resolve("nowhere"));
        assertThatThrownBy(() -> Template.write(link, "x")).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(directory.resolve("nowhere")).doesNotExist();
    }

    @Test
    void 候補がなければ空のひな形にする() {
        assertThat(Template.render("0.0.0", List.of()))
                .contains("# 候補がありませんでした。機能を手で書いてください。\n")
                .endsWith("features: []\n");
    }
}
