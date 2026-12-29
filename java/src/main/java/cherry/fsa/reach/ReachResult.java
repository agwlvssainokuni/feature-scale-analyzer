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

package cherry.fsa.reach;

import cherry.fsa.core.MethodSelector;
import cherry.fsa.data.Reach;
import java.util.List;

/**
 * 到達解析の結果。
 *
 * @param reaches 機能の ID、シグネチャの順
 * @param missing どのメソッドにも当てはまらなかった起点
 */
public record ReachResult(List<Reach> reaches, List<MissingEntrypoint> missing) {

    /** 定義に書かれているが、ソースに見つからない起点。 */
    public record MissingEntrypoint(String featureId, MethodSelector selector) {}
}
