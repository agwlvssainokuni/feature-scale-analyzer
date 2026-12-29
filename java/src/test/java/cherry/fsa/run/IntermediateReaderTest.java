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

package cherry.fsa.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.ImplicitRole;
import cherry.fsa.core.InputException;
import cherry.fsa.core.InputProblem;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.core.ReachKind;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.TypeUse;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.input.PlatformRule;
import cherry.fsa.input.Settings;
import cherry.fsa.input.Settings.Key;
import cherry.fsa.input.SettingsResolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IntermediateReaderTest {

    private static final MethodSignature RUN = MethodSignature.parse("p.A#run(java.lang.String[])");
    private static final MethodSignature INIT = MethodSignature.parse("p.A#<init>()");

    @TempDir
    Path work;

    private RunDirectory directory;
    private RunInfo run;
    private IntermediateData data;

    @BeforeEach
    void write() throws Exception {
        Settings settings = SettingsResolver.resolve(
                        new SettingsResolver.Arguments()
                                .put(Key.PROJECT_ROOT, "src")
                                .put(Key.ENTRYPOINTS, "e.yaml")
                                .put(Key.EXCLUDE, List.of("**/x/**", "y")),
                        List.of(),
                        work)
                .settings()
                .withDefaults(work);
        directory = RunDirectory.create(work.resolve("out"), Instant.EPOCH, new Random(1));
        run = new RunInfo(
                directory.runId(),
                "1.0",
                "0.0.0",
                Instant.parse("2026-01-02T03:04:05Z"),
                "元の実行",
                "report",
                settings,
                "sha256:0",
                List.of("**/gen/**"));
        data = new IntermediateData(
                "0.9",
                List.of(new FeatureDefinition("A", "説明 \"x\"\n2 行目", List.of(MethodSelector.parse("p.A#run")))),
                List.of(new PlatformRule("r", PlatformRule.MatchBy.GLOB, "**/common/**", 0)),
                List.of(
                        new FileMeasure(
                                "p/A.java",
                                ".",
                                null,
                                new LineCounts(9, 5, 3),
                                new LineCounts(4, 2, 1),
                                new LineCounts(5, 2, 1),
                                new LineCounts(0, 1, 1)),
                        new FileMeasure(
                                "p/B.java",
                                "core",
                                "syntax error",
                                new LineCounts(1, 0, 0),
                                LineCounts.ZERO,
                                new LineCounts(1, 0, 0),
                                LineCounts.ZERO)),
                List.of(new TypeRecord("p.A", "p/A.java", List.of("x.Y"), List.of("p.I"), false, true)),
                List.of(
                        new MethodRecord(
                                INIT,
                                "p/A.java",
                                3,
                                4,
                                ImplicitRole.INJECT_CONSTRUCTOR,
                                new LineCounts(1, 0, 0),
                                List.of()),
                        new MethodRecord(
                                RUN, "p/A.java", 5, 9, ImplicitRole.NORMAL, new LineCounts(3, 2, 1), List.of("x.Z"))),
                List.of(new TypeUse("p/A.java", RUN)),
                List.of(new CallSite("p/A.java", 6, 7, RUN, INIT, 2)),
                List.of(new UnresolvedCall(
                        "p/A.java", 7, 8, RUN, "x.y()", UnresolvedReason.RECEIVER_UNKNOWN, null)),
                List.of(new Reach("A", RUN, ReachKind.values()[0], 0, List.of(RUN))),
                List.of(
                        Diagnostic.info(DiagnosticKind.SINGLE_MODULE, null, null, "m"),
                        Diagnostic.warning(DiagnosticKind.CALL_UNRESOLVED, "p/A.java", 7, "x")));
        new IntermediateWriter(directory, run).write(data);
    }

    private IntermediateReader.SourceRun read() {
        return IntermediateReader.read(directory.path());
    }

    private Path replace(String name, String target, String replacement) throws IOException {
        Path file = directory.intermediate(name);
        String text = Files.readString(file);
        assertThat(text).contains(target);
        Files.writeString(file, text.replace(target, replacement));
        return file;
    }

    private InputProblem onlyProblem() {
        InputException e = catchThrowableOfType(InputException.class, this::read);
        assertThat(e).isNotNull();
        assertThat(e.problems()).hasSize(1);
        return e.problems().getFirst();
    }

    @Test
    void 書いたものを読むと同じになる() {
        IntermediateReader.SourceRun source = read();
        assertThat(source.data()).usingRecursiveComparison().isEqualTo(data);
        assertThat(source.run())
                .usingRecursiveComparison()
                .ignoringFields("settings")
                .isEqualTo(run);
        for (Key key : Key.values()) {
            assertThat(source.run().settings().plainValue(key))
                    .as(key.id())
                    .isEqualTo(run.settings().plainValue(key));
        }
    }

    @Test
    void 値どうしの食い違いを見つける() throws Exception {
        replace("methods.jsonl", "\"startLine\":5", "\"startLine\":10");
        assertThat(onlyProblem().line()).isEqualTo(2);
        write();
        Path files = replace("files.jsonl", "\"code\":9", "\"code\":8");
        InputProblem totals = onlyProblem();
        assertThat(totals.file()).isEqualTo(files.toString());
        assertThat(totals.item()).isEqualTo("totals");
        write();
        replace("reach.jsonl", "\"featureId\":\"A\"", "\"featureId\":\"B\"");
        assertThat(onlyProblem().reason()).contains("features.jsonl にない機能");
        write();
        replace("type-uses.jsonl", "p/A.java", "p/C.java");
        assertThat(onlyProblem().reason()).contains("files.jsonl にないファイル");
        write();
        replace("methods.jsonl", "\"relativePath\":\"p/A.java\"", "\"relativePath\":\"p/C.java\"");
        assertThatThrownBy(this::read).isInstanceOf(InputException.class);
    }

    @Test
    void 形の違う行を見つける() throws Exception {
        Path file = directory.intermediate("types.jsonl");
        Files.writeString(file, "{\"runId\":1}\n[]\n\n{\"a\":1,\"a\":2}\n");
        InputException e = catchThrowableOfType(InputException.class, this::read);
        assertThat(e.problems()).extracting(InputProblem::line).containsExactly(1, 2, 4);
    }

    @Test
    void ない項目と版の違いを見つける() throws Exception {
        replace("run.json", "\"schemaVersion\" : \"2.0\"", "\"schemaVersion\" : \"1.0\"");
        assertThat(onlyProblem().reason()).contains("この版のツールでは読めません");
        write();
        Files.delete(directory.intermediate("reach.jsonl"));
        assertThat(onlyProblem().file()).endsWith("reach.jsonl");
    }

    /** どう壊しても、入力の誤りになるか、正しい中間データとして読めるかのどちらかになる。 */
    @Test
    void 壊れた中間データで内部エラーにならない() throws Exception {
        Random random = new Random(20260102);
        List<String> names = List.of(
                "run.json",
                "features.jsonl",
                "platform-rules.jsonl",
                "files.jsonl",
                "types.jsonl",
                "methods.jsonl",
                "type-uses.jsonl",
                "callsites.jsonl",
                "unresolved.jsonl",
                "reach.jsonl",
                "diagnostics.jsonl");
        String[] pieces = {"", "null", "-1", "1e999", "\"\"", "[", "{", "}", "\"", "99999999999", "true", "#", "\\u0000"};
        int rejected = 0;
        for (int i = 0; i < 400; i++) {
            Path file = directory.intermediate(names.get(random.nextInt(names.size())));
            String original = Files.readString(file);
            int start = random.nextInt(original.length());
            int end = Math.min(original.length(), start + random.nextInt(12));
            String broken = original.substring(0, start)
                    + pieces[random.nextInt(pieces.length)]
                    + original.substring(end);
            Files.writeString(file, broken);
            try {
                read();
            } catch (InputException e) {
                rejected++;
                assertThat(e.problems()).isNotEmpty();
            } catch (RuntimeException e) {
                throw new AssertionError("internal error for " + file + ":\n" + broken, e);
            }
            Files.writeString(file, original);
        }
        assertThat(rejected).isGreaterThan(250);
    }
}
