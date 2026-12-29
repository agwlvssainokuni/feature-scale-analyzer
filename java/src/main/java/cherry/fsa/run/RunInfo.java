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
