package cherry.fsa.report;

import cherry.fsa.allocate.Allocation;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.UnresolvedCall;
import cherry.fsa.run.RunInfo;
import java.util.List;

/** 出力するもの。どの形式も、ここから同じ値を書く。 */
public record ReportModel(
        RunInfo run, Allocation allocation, List<UnresolvedCall> unresolved, List<FileMeasure> unparsedFiles) {}
