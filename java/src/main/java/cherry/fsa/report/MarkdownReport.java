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

package cherry.fsa.report;

import cherry.fsa.allocate.Allocation;
import cherry.fsa.allocate.FeatureSize;
import cherry.fsa.allocate.Reconciliation;
import cherry.fsa.core.AllocationMode;
import cherry.fsa.core.Bucket;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InternalException;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.LineClass;
import cherry.fsa.core.ShareKind;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.data.UnresolvedReason;
import cherry.fsa.input.Language;
import cherry.fsa.input.Settings;
import cherry.fsa.json.JsonFile;
import cherry.fsa.run.RunInfo;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** 人が読むための Markdown のレポート。 */
final class MarkdownReport {

    /** 未解決の呼び出しを、理由ごとに一覧へ出す件数。 */
    private static final int MAX_CALLS_PER_REASON = 50;

    private final StringBuilder out = new StringBuilder();
    private final ReportModel model;
    private final RunInfo run;
    private final Allocation allocation;
    private final Language language;

    private MarkdownReport(ReportModel model) {
        this.model = model;
        this.run = model.run();
        this.allocation = model.allocation();
        this.language = run.settings().language();
    }

    /** @param csvGuarded csv で、式として動かないように {@code '} を付けた値があったか */
    static void write(Path path, ReportModel model, boolean csvGuarded) {
        String text = new MarkdownReport(model).text(csvGuarded);
        try (OutputStream file = JsonFile.create(path)) {
            file.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new InternalException("cannot write " + path + ": " + e, e);
        }
    }

    private String text(boolean csvGuarded) {
        header();
        reconciliation();
        features();
        platform();
        buckets();
        review();
        method(csvGuarded);
        return out.toString();
    }

    // ---- 書き方 ----

    private void line(Message message, Object... values) {
        out.append(message.text(language, values)).append('\n');
    }

    /** 前に空行を置いて書く。 */
    private void block(Message message, Object... values) {
        out.append('\n');
        line(message, values);
    }

    /** 表の 1 行。文字列は、表と Markdown の書き方を壊さないようにして入れる。数はそのまま入れる。 */
    private void row(Object... cells) {
        for (Object cell : cells) {
            out.append("| ").append(cell instanceof String text ? escaped(text) : cell).append(' ');
        }
        out.append("|\n");
    }

    private static String escaped(String text) {
        // <init> などが HTML のタグとして消えないよう、< も逃がす
        return DisplayText.quote(text).replace("|", "\\|").replace("<", "\\<");
    }

    private void amountsRow(String label, LineAmounts amounts) {
        row(label, amounts.code().rounded(), amounts.comment().rounded(), amounts.blank().rounded());
    }

    // ---- 節 ----

    private void header() {
        line(Message.TITLE);
        block(Message.RUN_ID, run.runId());
        if (run.sourceRunId() != null) {
            line(Message.SOURCE_RUN_ID, DisplayText.quote(run.sourceRunId()));
        }
        line(Message.RULESET_VERSION, DisplayText.quote(run.rulesetVersion()));
        line(Message.TOOL_VERSION, run.toolVersion());
        line(Message.STARTED_AT, DateTimeFormatter.ISO_INSTANT.format(run.startedAt()));
        line(Message.ALLOCATION_MODE, allocation.mode());
        line(
                Message.DIAGNOSTICS,
                model.unresolved().size(),
                model.unparsedFiles().size());
    }

    private void reconciliation() {
        Reconciliation result = allocation.reconciliation();
        block(Message.RECONCILIATION_HEADING);
        block(Message.RECONCILIATION_DESCRIPTION);
        block(Message.RECONCILIATION_TABLE);
        for (LineClass lineClass : LineClass.values()) {
            row(
                    lineClass.name().toLowerCase(Locale.ROOT),
                    result.grandTotal().get(lineClass),
                    result.sumOfTargets().get(lineClass).rounded(),
                    result.difference().get(lineClass),
                    result.difference().get(lineClass).isZero() ? "OK" : "NG");
        }
        block(Message.RECONCILIATION_OVERALL, result.status());
        if (!result.isOk()) {
            block(Message.TARGETS_HEADING);
            block(Message.TARGETS_TABLE);
            for (FeatureSize size : allocation.features()) {
                exactRow(Message.TARGET_FEATURE.text(language, size.featureId()), size.total());
            }
            allocation.buckets().forEach((bucket, amounts) -> exactRow(label(bucket), amounts));
        }
        if (!result.roundingNotes().isEmpty()) {
            block(Message.ROUNDING_NOTE);
            out.append('\n');
            result.roundingNotes()
                    .forEach(note -> line(
                            Message.ROUNDING_NOTE_ITEM,
                            note.lineClass().name().toLowerCase(Locale.ROOT),
                            note.displayedSum(),
                            note.total(),
                            note.difference()));
        }
    }

    private void exactRow(String label, LineAmounts amounts) {
        row(label, amounts.code(), amounts.comment(), amounts.blank());
    }

    private String label(Bucket bucket) {
        Message message = switch (bucket) {
            case PLATFORM -> Message.BUCKET_PLATFORM;
            case UNREACHED -> Message.BUCKET_UNREACHED;
            case UNATTRIBUTED -> Message.BUCKET_UNATTRIBUTED;
            case UNPARSED -> Message.BUCKET_UNPARSED;
        };
        return message.text(language);
    }

    private void features() {
        block(Message.FEATURES_HEADING);
        block(Message.FEATURES_DESCRIPTION);
        if (allocation.features().isEmpty()) {
            block(Message.FEATURES_EMPTY);
            return;
        }
        block(Message.FEATURES_TABLE);
        for (FeatureSize size : allocation.features()) {
            row(
                    size.featureId(),
                    size.total().code().rounded(),
                    size.total().comment().rounded(),
                    size.total().blank().rounded(),
                    size.byKind().get(ShareKind.DIRECT).code().rounded(),
                    size.byKind().get(ShareKind.ALLOCATED).code().rounded(),
                    size.byKind().get(ShareKind.IMPLICIT).code().rounded(),
                    size.reachedMethodCount());
        }
    }

    private void platform() {
        block(Message.PLATFORM_HEADING);
        block(Message.PLATFORM_DESCRIPTION);
        if (allocation.platformByRule().isEmpty()) {
            block(Message.PLATFORM_EMPTY);
            return;
        }
        block(Message.PLATFORM_TABLE);
        allocation.platformByRule().forEach(this::amountsRow);
        amountsRow(Message.PLATFORM_TOTAL.text(language), allocation.buckets().get(Bucket.PLATFORM));
    }

    private void buckets() {
        block(Message.BUCKETS_HEADING);
        block(Message.BUCKETS_DESCRIPTION);
        block(Message.BUCKETS_TABLE);
        for (Bucket bucket : List.of(Bucket.UNREACHED, Bucket.UNATTRIBUTED, Bucket.UNPARSED)) {
            amountsRow(label(bucket), allocation.buckets().get(bucket));
        }
    }

    private void review() {
        block(Message.REVIEW_HEADING);
        block(Message.UNRESOLVED_HEADING);
        if (model.unresolved().isEmpty()) {
            block(Message.UNRESOLVED_NONE);
        } else {
            unresolved();
        }
        block(Message.UNPARSED_HEADING);
        if (model.unparsedFiles().isEmpty()) {
            block(Message.UNPARSED_NONE);
        } else {
            block(Message.UNPARSED_TABLE);
            for (FileMeasure file : model.unparsedFiles()) {
                row(file.relativePath(), file.failureReason());
            }
        }
    }

    private void unresolved() {
        block(Message.UNRESOLVED_COUNTS_TABLE);
        for (UnresolvedReason reason : UnresolvedReason.values()) {
            int count = callsOf(reason).size();
            if (count > 0) {
                row(reason.name(), count);
            }
        }
        for (UnresolvedReason reason : UnresolvedReason.values()) {
            List<UnresolvedCall> calls = callsOf(reason);
            if (calls.isEmpty()) {
                continue;
            }
            block(Message.UNRESOLVED_REASON_HEADING, reason, calls.size());
            block(Message.UNRESOLVED_TABLE);
            calls.stream()
                    .limit(MAX_CALLS_PER_REASON)
                    .forEach(call ->
                            row(call.relativePath(), call.line(), call.caller().text(), call.expression()));
            if (calls.size() > MAX_CALLS_PER_REASON) {
                block(Message.UNRESOLVED_MORE, calls.size() - MAX_CALLS_PER_REASON);
            }
        }
    }

    private List<UnresolvedCall> callsOf(UnresolvedReason reason) {
        return model.unresolved().stream()
                .filter(call -> call.reason() == reason)
                .toList();
    }

    private void method(boolean csvGuarded) {
        block(Message.METHOD_HEADING);
        block(Message.METHOD_MEASUREMENT);
        line(
                allocation.mode() == AllocationMode.EQUAL_REACH
                        ? Message.METHOD_EQUAL_REACH
                        : Message.METHOD_CALL_COUNT);
        line(Message.RULESET_VERSION, DisplayText.quote(run.rulesetVersion()));
        if (run.sourceRunId() != null) {
            line(Message.METHOD_SOURCE_RUN, DisplayText.quote(run.sourceRunId()));
        }
        if (!run.definitionExcludes().isEmpty()) {
            List<String> globs = run.definitionExcludes().stream()
                    .map(glob -> "`" + DisplayText.quote(glob) + "`")
                    .toList();
            line(Message.METHOD_DEFINITION_EXCLUDES, String.join(", ", globs));
        }
        line(csvGuarded ? Message.METHOD_CSV_GUARDED : Message.METHOD_CSV_NOT_GUARDED);
        block(Message.SETTINGS_HEADING);
        block(Message.SETTINGS_TABLE);
        Settings settings = run.settings();
        for (Settings.Key key : Settings.Key.values()) {
            Object value = settings.plainValue(key);
            String text = value instanceof List<?> list
                    ? String.join(",", list.stream().map(Object::toString).toList())
                    : Objects.toString(value, "");
            row(key.id(), text, settings.origin(key).id());
        }
    }
}
