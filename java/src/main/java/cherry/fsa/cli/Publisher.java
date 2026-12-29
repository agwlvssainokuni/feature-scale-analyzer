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

/** 中間データを書き、按分して、結果を書く。{@code analyze} と {@code report} で同じ。 */
final class Publisher {

    /** 実行のディレクトリを作った後の処理。終了コードを返す。 */
    interface Work {
        int run() throws Exception;
    }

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
    int keepOnFailure(Work work) throws Exception {
        try {
            return work.run();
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
