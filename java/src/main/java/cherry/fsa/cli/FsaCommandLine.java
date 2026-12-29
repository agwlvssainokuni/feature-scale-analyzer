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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import java.util.List;
import java.util.stream.Collectors;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.OptionSpec;

/** 引数を解釈して、サブコマンドを動かす。例外はここですべて受けて、終了コードに変える。 */
final class FsaCommandLine {

    static final int OK = 0;
    static final int INPUT_ERROR = 1;
    static final int NOT_RECONCILED = 2;
    static final int INTERNAL_ERROR = 3;

    private static final String SUBCOMMANDS = "analyze・suggest-entrypoints・report";

    @Command(name = "fsa", mixinStandardHelpOptions = true, description = "機能別のコード規模を計測します。")
    private static final class Root {}

    private final Console console;
    private final CommandLine commandLine;

    FsaCommandLine(Console console, Environment environment) {
        this.console = console;
        this.commandLine = new CommandLine(new Root())
                .addSubcommand(new AnalyzeCommand(console, environment))
                .addSubcommand(new SuggestEntrypointsCommand(console, environment))
                .addSubcommand(new ReportCommand(console, environment))
                // @ で始まる値を、引数を書いたファイルとして開かない
                .setExpandAtFiles(false)
                .setOut(console.out())
                .setErr(console.err())
                .setColorScheme(CommandLine.Help.defaultColorScheme(ansi()))
                .setParameterExceptionHandler((e, args) -> argumentError(e))
                .setExecutionExceptionHandler((e, command, result) -> executionError(e));
        String version = "fsa " + Environment.toolVersion();
        commandLine.getCommandSpec().version(version);
        commandLine.getSubcommands().values().forEach(command -> command.getCommandSpec()
                .version(version));
    }

    /**
     * 使い方に色を付けるのは、画面に出すときだけにする。picocli だけに任せると、Windows の Git Bash では、
     * ファイルやパイプに書くときにも色の制御文字が入る。
     */
    private static CommandLine.Help.Ansi ansi() {
        java.io.Console terminal = System.console();
        return terminal != null && terminal.isTerminal() ? CommandLine.Help.Ansi.AUTO : CommandLine.Help.Ansi.OFF;
    }

    int run(String... args) {
        try {
            if (args.length == 0) {
                return argumentError(
                        "サブコマンドがありません。使えるサブコマンドは " + SUBCOMMANDS
                                + " です（例：fsa analyze --project-root <対象ルート> --entrypoints <定義>。使い方は fsa --help）。");
            }
            return commandLine.execute(args);
        } catch (Exception | StackOverflowError | OutOfMemoryError e) {
            return internalError(e);
        } finally {
            console.out().flush();
            console.err().flush();
        }
    }

    private int argumentError(String reason) {
        console.error(reason);
        console.error("  直し方：使い方を fsa <サブコマンド> --help で確かめてください（サブコマンドは " + SUBCOMMANDS + "）。");
        return INPUT_ERROR;
    }

    private int argumentError(CommandLine.ParameterException e) {
        return argumentError(
                switch (e) {
                    case CommandLine.MissingParameterException missing
                    when !missing.getMissing().isEmpty() ->
                        "必須の引数がありません："
                                + missing.getMissing().stream()
                                        .map(spec -> spec instanceof OptionSpec option
                                                ? option.longestName()
                                                : spec.paramLabel())
                                        .collect(Collectors.joining(", "));
                    case CommandLine.UnmatchedArgumentException unmatched -> unmatched(unmatched);
                    default -> "引数に誤りがあります：" + DisplayText.quote(e.getMessage());
                });
    }

    private String unmatched(CommandLine.UnmatchedArgumentException e) {
        List<String> arguments = e.getUnmatched();
        boolean subcommand = e.getCommandLine() == commandLine
                && !arguments.isEmpty()
                && !arguments.getFirst().startsWith("-");
        return subcommand
                ? "知らないサブコマンドです：" + DisplayText.quote(arguments.getFirst()) + "。使えるサブコマンドは " + SUBCOMMANDS
                        + " です（使い方は fsa --help で確かめてください）。"
                : "知らない引数です：" + DisplayText.quote(String.join(" ", arguments));
    }

    private int executionError(Exception e) {
        if (e instanceof InputException input) {
            console.problems(input.problems());
            return INPUT_ERROR;
        }
        return internalError(e);
    }

    private int internalError(Throwable e) {
        String message = e.getMessage() == null ? "" : ": " + DisplayText.quote(e.getMessage());
        console.error(
                "内部エラー：" + e.getClass().getName() + message + "（詳しい情報は --verbose を付けて実行すると標準エラーに出ます）");
        if (console.isVerbose()) {
            e.printStackTrace(console.err());
        }
        return INTERNAL_ERROR;
    }
}
