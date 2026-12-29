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

package cherry.fsa.allocate;

import cherry.fsa.core.AllocationMode;
import cherry.fsa.data.FileMeasure;
import cherry.fsa.data.MethodRecord;
import cherry.fsa.data.Reach;
import cherry.fsa.data.TypeRecord;
import cherry.fsa.data.TypeUse;
import cherry.fsa.input.PlatformRule;
import java.util.List;

/**
 * 按分に要るもの。解析の部品を使わずに中間データだけから組み立てられるので、按分だけをやり直せる。
 *
 * @param featureIds 機能の ID。何にも到達しない機能も含む
 * @param typeUses メソッドのないファイルの型を使うメソッド
 * @param rules 基盤コード定義の規則（定義に書いた順）
 */
public record AllocationInput(
        AllocationMode mode,
        List<String> featureIds,
        List<FileMeasure> files,
        List<TypeRecord> types,
        List<MethodRecord> methods,
        List<TypeUse> typeUses,
        List<Reach> reaches,
        List<PlatformRule> rules) {}
