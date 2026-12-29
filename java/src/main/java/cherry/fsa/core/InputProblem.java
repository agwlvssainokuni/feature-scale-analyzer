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

package cherry.fsa.core;

/**
 * 入力の誤り 1 件。
 *
 * @param file ファイル。分からなければ null
 * @param line 1 から数えた行。分からなければ null
 * @param item 項目の位置かオプションの名前。なければ null
 * @param reason なぜ誤りか
 * @param fix どう直すか
 */
public record InputProblem(String file, Integer line, String item, String reason, String fix) {}
