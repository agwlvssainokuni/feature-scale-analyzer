package cherry.fsa.run;

import cherry.fsa.input.Settings;
import java.time.Instant;
import java.util.List;

/**
 * 実行の情報。{@code run.json} に書く。
 *
 * @param sourceRunId {@code report} の元の実行の ID。{@code analyze} なら null
 * @param command 実行したサブコマンド
 * @param entrypointDefinitionDigest エントリポイント定義の中身の digest
 * @param definitionExcludes エントリポイント定義に書かれた除外の glob
 */
public record RunInfo(
        String runId,
        String rulesetVersion,
        String toolVersion,
        Instant startedAt,
        String sourceRunId,
        String command,
        Settings settings,
        String entrypointDefinitionDigest,
        List<String> definitionExcludes) {}
