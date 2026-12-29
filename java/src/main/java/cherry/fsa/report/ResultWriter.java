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

import cherry.fsa.allocate.FeatureSize;
import cherry.fsa.allocate.Reconciliation;
import cherry.fsa.allocate.Share;
import cherry.fsa.core.Bucket;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.ShareKind;
import cherry.fsa.input.Format;
import cherry.fsa.json.JsonFile;
import cherry.fsa.json.Table;
import cherry.fsa.run.RunDirectory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 結果を、選ばれた形式で書く。{@code reconciliation.json} は必ず最後に書くので、あれば最後まで書けている。 */
public final class ResultWriter {

    private record BucketSize(Bucket bucket, LineAmounts amounts) {}

    private final RunDirectory directory;
    private final ReportModel model;
    private final List<BucketSize> buckets = new ArrayList<>();

    private ResultWriter(RunDirectory directory, ReportModel model) {
        this.directory = directory;
        this.model = model;
        model.allocation().buckets().forEach((bucket, amounts) -> buckets.add(new BucketSize(bucket, amounts)));
    }

    public static void write(RunDirectory directory, ReportModel model) {
        new ResultWriter(directory, model).write(model.run().settings().formats());
    }

    private void write(List<Format> formats) {
        Table<FeatureSize> features = featureTable();
        List<FeatureSize> sizes = model.allocation().features();
        List<Share> shares = model.allocation().shares();
        if (formats.contains(Format.JSONL)) {
            JsonFile.writeLines(directory.result("features.jsonl"), withLineBreakdown(featureTable()), sizes);
            JsonFile.writeLines(directory.result("buckets.jsonl"), bucketTable(), buckets);
            JsonFile.writeLines(directory.result("shares.jsonl"), shareTable(), shares);
        }
        if (formats.contains(Format.JSON)) {
            JsonFile.writeDocument(directory.result("result.json"), resultDocument());
        }
        boolean guarded = false;
        if (formats.contains(Format.CSV)) {
            guarded |= CsvFile.write(directory.result("features.csv"), features, sizes);
            guarded |= CsvFile.write(directory.result("buckets.csv"), bucketTable(), buckets);
            guarded |= CsvFile.write(directory.result("shares.csv"), shareTable(), shares);
        }
        if (formats.contains(Format.MD)) {
            MarkdownReport.write(directory.report(), model, guarded);
        }
        JsonFile.writeDocument(directory.result("reconciliation.json"), reconciliationDocument());
    }

    private <T> Table<T> table() {
        return new Table<T>()
                .column("runId", item -> model.run().runId())
                .column("rulesetVersion", item -> model.run().rulesetVersion())
                .column("allocationMode", item -> model.allocation().mode());
    }

    private static <T> Table<T> amounts(Table<T> table, Function<T, LineAmounts> amounts) {
        return table.column("code", item -> amounts.apply(item).code())
                .column("comment", item -> amounts.apply(item).comment())
                .column("blank", item -> amounts.apply(item).blank());
    }

    private static <T> Table<T> displayed(Table<T> table, Function<T, LineAmounts> amounts) {
        return table.column("codeDisplay", item -> amounts.apply(item).code().rounded())
                .column("commentDisplay", item -> amounts.apply(item).comment().rounded())
                .column("blankDisplay", item -> amounts.apply(item).blank().rounded());
    }

    private Table<FeatureSize> featureTable() {
        Table<FeatureSize> table = this.<FeatureSize>table().column("featureId", FeatureSize::featureId);
        displayed(amounts(table, FeatureSize::total), FeatureSize::total);
        return table.column("directCode", size -> size.byKind().get(ShareKind.DIRECT).code())
                .column("allocatedCode", size -> size.byKind().get(ShareKind.ALLOCATED).code())
                .column("implicitCode", size -> size.byKind().get(ShareKind.IMPLICIT).code())
                .column("reachedMethodCount", FeatureSize::reachedMethodCount);
    }

    /** csv には書かない、comment と blank の内訳を足す。 */
    private static Table<FeatureSize> withLineBreakdown(Table<FeatureSize> table) {
        return table.column("directComment", size -> size.byKind().get(ShareKind.DIRECT).comment())
                .column("directBlank", size -> size.byKind().get(ShareKind.DIRECT).blank())
                .column("allocatedComment", size -> size.byKind().get(ShareKind.ALLOCATED).comment())
                .column("allocatedBlank", size -> size.byKind().get(ShareKind.ALLOCATED).blank())
                .column("implicitComment", size -> size.byKind().get(ShareKind.IMPLICIT).comment())
                .column("implicitBlank", size -> size.byKind().get(ShareKind.IMPLICIT).blank());
    }

    private Table<BucketSize> bucketTable() {
        Table<BucketSize> table = this.<BucketSize>table().column("bucket", BucketSize::bucket);
        return displayed(amounts(table, BucketSize::amounts), BucketSize::amounts);
    }

    private Table<Share> shareTable() {
        Table<Share> table = new Table<Share>()
                .column("runId", share -> model.run().runId())
                .column("target", share -> share.featureId() != null ? "FEATURE" : "BUCKET")
                .column("featureId", Share::featureId)
                .column("bucket", Share::bucket)
                .column("signature", Share::signature)
                .column("relativePath", Share::relativePath)
                .column("shareKind", Share::kind)
                .column("matchedRuleId", Share::ruleId);
        return amounts(table, Share::amounts).column("lineScope", Share::scope);
    }

    private Map<String, Object> resultDocument() {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("runId", model.run().runId());
        document.put("rulesetVersion", model.run().rulesetVersion());
        document.put("allocationMode", model.allocation().mode());
        document.put("features", rows(withLineBreakdown(featureTable()), model.allocation().features()));
        document.put("buckets", rows(bucketTable(), buckets));
        document.put("shares", rows(shareTable(), model.allocation().shares()));
        document.put("reconciliation", reconciliationDocument());
        return document;
    }

    private static <T> List<Map<String, Object>> rows(Table<T> table, List<T> items) {
        return items.stream().map(table::row).toList();
    }

    private Map<String, Object> reconciliationDocument() {
        Reconciliation reconciliation = model.allocation().reconciliation();
        List<Map<String, Object>> targets = new ArrayList<>();
        model.allocation()
                .features()
                .forEach(size -> targets.add(target("FEATURE", size.featureId(), null, size.total())));
        buckets.forEach(size -> targets.add(target("BUCKET", null, size.bucket(), size.amounts())));
        Table<Reconciliation.RoundingNote> notes = new Table<Reconciliation.RoundingNote>()
                .column("lineClass", Reconciliation.RoundingNote::lineClass)
                .column("displayedSum", Reconciliation.RoundingNote::displayedSum)
                .column("total", Reconciliation.RoundingNote::total)
                .column("diff", Reconciliation.RoundingNote::difference);

        Map<String, Object> document = new LinkedHashMap<>();
        document.put("runId", model.run().runId());
        document.put("status", reconciliation.status());
        document.put("grandTotals", reconciliation.grandTotal());
        document.put("sumOfTargets", targets);
        document.put("diff", reconciliation.difference());
        document.put("displayRoundingNotes", rows(notes, reconciliation.roundingNotes()));
        return document;
    }

    private static Map<String, Object> target(String kind, String featureId, Bucket bucket, LineAmounts amounts) {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("target", kind);
        target.put("featureId", featureId);
        target.put("bucket", bucket);
        target.put("code", amounts.code());
        target.put("comment", amounts.comment());
        target.put("blank", amounts.blank());
        return target;
    }
}
