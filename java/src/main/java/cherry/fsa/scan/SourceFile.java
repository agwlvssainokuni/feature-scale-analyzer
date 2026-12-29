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

package cherry.fsa.scan;

import java.nio.file.Path;

/**
 * 計測の対象のソースファイル。
 *
 * @param relativePath 対象ルートからの相対パス（{@code /} 区切り）
 * @param module 属するモジュールのパス
 */
public record SourceFile(String relativePath, Path path, String module) {}
