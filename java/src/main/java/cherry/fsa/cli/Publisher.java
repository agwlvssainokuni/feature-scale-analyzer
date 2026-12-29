package cherry.fsa.cli;

import cherry.fsa.allocate.Allocation;
import cherry.fsa.allocate.Allocator;
import cherry.fsa.allocate.Reconciliation;
import cherry.fsa.report.Message;
import cherry.fsa.report.ReportModel;
import cherry.fsa.report.ResultWriter;
import cherry.fsa.run.IntermediateData;
import cherry.fsa.run.IntermediateWriter;
import cherry.fsa.run.RunDirectory;
import cherry.fsa.run.RunInfo;
import java.util.concurrent.Callable;

/** 中間データを書き、按分して、結果を書く。{@code analyze} と {@code report} で同じ。 */
final class Publisher {

    private final Console console;
    private final RunDirectory directory;

    Publisher(Console console, RunDirectory directory) {
        this.console = console;
        this.directory = directory;
        console.log(getClass(), "created run directory " + directory.path());
    }

    RunDirectory directory() {
        return directory;
    }

    /** 失敗したら、調べられるように実行のディレクトリを残したことを知らせる。 */
    int keepOnFailure(Callable<Integer> task) throws Exception {
        try {
            return task.call();
        } catch (Exception | Error e) {
            console.warn(Message.RUN_DIRECTORY_KEPT, directory.path());
            throw e;
        }
    }

    /** @return 終了コード */
    int publish(RunInfo run, IntermediateData data) {
        IntermediateWriter writer = new IntermediateWriter(directory, run);
        writer.write(data);
        Allocation allocation =
                Allocator.allocate(data.toAllocationInput(run.settings().allocation()));
        writer.append(allocation.diagnostics());
        allocation.diagnostics().forEach(diagnostic -> console.log(getClass(), diagnostic.toString()));
        ResultWriter.write(directory, new ReportModel(run, allocation, data.unresolved(), data.unparsedFiles()));

        Reconciliation reconciliation = allocation.reconciliation();
        console.print(Message.PROGRESS_ALLOCATE, reconciliation.status());
        String status = reconciliation.isOk()
                ? reconciliation.status()
                : Message.SUMMARY_NG.text(
                        console.language(),
                        reconciliation.difference().code(),
                        reconciliation.difference().comment(),
                        reconciliation.difference().blank());
        console.print(
                Message.SUMMARY,
                status,
                data.unresolved().size(),
                data.unparsedFiles().size(),
                directory.path());
        return reconciliation.isOk() ? FsaCommandLine.OK : FsaCommandLine.NOT_RECONCILED;
    }
}
