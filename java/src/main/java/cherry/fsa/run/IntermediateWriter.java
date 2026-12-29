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

import cherry.fsa.core.Diagnostic;
import cherry.fsa.data.CallSite;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.TypeUse;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.input.FeatureDefinition;
import cherry.fsa.input.PlatformRule;
import cherry.fsa.input.Settings;
import cherry.fsa.json.JsonFile;
import cherry.fsa.json.Table;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 中間データを {@code intermediate/} に書く。{@code run.json} を最後に書くので、あれば最後まで書けている。 */
public final class IntermediateWriter {

    /** 中間データの形式の版。互換のない変更をしたら、大きい方の番号を上げる。 */
    static final String SCHEMA_VERSION = "2.0";

    private static final String DIAGNOSTICS = "diagnostics.jsonl";

    private final RunDirectory directory;
    private final RunInfo run;

    public IntermediateWriter(RunDirectory directory, RunInfo run) {
        this.directory = directory;
        this.run = run;
    }

    public void write(IntermediateData data) {
        String measured = data.rulesetVersion();
        write(
                "features.jsonl",
                this.<FeatureDefinition>table(measured)
                        .column("featureId", FeatureDefinition::featureId)
                        .column("description", FeatureDefinition::description)
                        .column("entrypoints", FeatureDefinition::entrypoints),
                data.features());
        write(
                "platform-rules.jsonl",
                this.<PlatformRule>table(run.rulesetVersion())
                        .column("ruleId", PlatformRule::ruleId)
                        .column("granularity", rule -> rule.matchBy().granularity())
                        .column("matchBy", PlatformRule::matchBy)
                        .column("pattern", PlatformRule::pattern),
                data.platformRules());
        write(
                "files.jsonl",
                this.<FileMeasure>table(measured)
                        .column("relativePath", FileMeasure::relativePath)
                        .column("module", FileMeasure::module)
                        .column("parseStatus", file -> file.isParsed() ? "PARSED" : "UNPARSED")
                        .column("parseFailureReason", FileMeasure::failureReason)
                        .column("totals", FileMeasure::totals)
                        .column("inMethod", FileMeasure::inMethod)
                        .column("outsideMethod", FileMeasure::outsideMethod)
                        .column("unattributed", FileMeasure::unattributed),
                data.files());
        write(
                "types.jsonl",
                this.<TypeRecord>table(measured)
                        .column("fqcn", TypeRecord::fqcn)
                        .column("relativePath", TypeRecord::relativePath)
                        .column("annotations", TypeRecord::annotations)
                        .column("supertypes", TypeRecord::supertypes)
                        .column("isInterface", TypeRecord::isInterface)
                        .column("isSpringComponent", TypeRecord::isSpringComponent),
                data.types());
        write(
                "methods.jsonl",
                this.<MethodRecord>table(measured)
                        .column("signature", MethodRecord::signature)
                        .column("relativePath", MethodRecord::relativePath)
                        .column("startLine", MethodRecord::startLine)
                        .column("endLine", MethodRecord::endLine)
                        .column("implicitRole", MethodRecord::implicitRole)
                        .column("inMethod", MethodRecord::inMethod)
                        .column("annotations", MethodRecord::annotations),
                data.methods());
        write(
                "type-uses.jsonl",
                this.<TypeUse>table(measured)
                        .column("relativePath", TypeUse::relativePath)
                        .column("user", TypeUse::user),
                data.typeUses());
        write(
                "callsites.jsonl",
                this.<CallSite>table(measured)
                        .column("callSiteId", CallSite::id)
                        .column("caller", CallSite::caller)
                        .column("callee", CallSite::callee)
                        .column("relativePath", CallSite::relativePath)
                        .column("line", CallSite::line)
                        .column("column", CallSite::column)
                        .column("dispatchTargetCount", CallSite::dispatchTargetCount),
                data.callSites());
        write(
                "unresolved.jsonl",
                this.<UnresolvedCall>table(measured)
                        .column("callSiteId", UnresolvedCall::id)
                        .column("caller", UnresolvedCall::caller)
                        .column("expressionText", UnresolvedCall::expression)
                        .column("reason", UnresolvedCall::reason)
                        .column("relativePath", UnresolvedCall::relativePath)
                        .column("line", UnresolvedCall::line),
                data.unresolved());
        write(
                "reach.jsonl",
                this.<Reach>table(measured)
                        .column("featureId", Reach::featureId)
                        .column("signature", Reach::signature)
                        .column("reachKind", Reach::kind)
                        .column("callCount", Reach::callCount)
                        .column("shortestPath", Reach::shortestPath),
                data.reaches());
        write(DIAGNOSTICS, diagnostics(measured), data.diagnostics());
        JsonFile.writeDocument(directory.intermediate("run.json"), runDocument());
    }

    /** 按分の段階の診断を足す。 */
    public void append(List<Diagnostic> diagnostics) {
        JsonFile.appendLines(
                directory.intermediate(DIAGNOSTICS), diagnostics(run.rulesetVersion()), diagnostics);
    }

    private <T> void write(String name, Table<T> table, List<T> items) {
        JsonFile.writeLines(directory.intermediate(name), table, items);
    }

    private <T> Table<T> table(String rulesetVersion) {
        return new Table<T>().column("runId", item -> run.runId()).column("rulesetVersion", item -> rulesetVersion);
    }

    private Table<Diagnostic> diagnostics(String rulesetVersion) {
        return this.<Diagnostic>table(rulesetVersion)
                .column("severity", Diagnostic::severity)
                .column("kind", Diagnostic::kind)
                .column("relativePath", Diagnostic::relativePath)
                .column("line", Diagnostic::line)
                .column("message", Diagnostic::message);
    }

    private Map<String, Object> runDocument() {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("schemaVersion", SCHEMA_VERSION);
        document.put("runId", run.runId());
        document.put("rulesetVersion", run.rulesetVersion());
        document.put("toolVersion", run.toolVersion());
        document.put("startedAt", DateTimeFormatter.ISO_INSTANT.format(run.startedAt()));
        document.put("sourceRunId", run.sourceRunId());
        document.put("settings", settings());
        document.put("entrypointDefinitionDigest", run.entrypointDefinitionDigest());
        document.put("definitionExcludes", run.definitionExcludes());
        return document;
    }

    private Map<String, Object> settings() {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("command", run.command());
        Map<String, Object> sources = new TreeMap<>(Comparator.naturalOrder());
        Arrays.stream(Settings.Key.values()).forEach(key -> {
            settings.put(key.id(), run.settings().plainValue(key));
            sources.put(key.id(), run.settings().origin(key).id());
        });
        settings.put("sourceOfEachValue", sources);
        return settings;
    }
}
