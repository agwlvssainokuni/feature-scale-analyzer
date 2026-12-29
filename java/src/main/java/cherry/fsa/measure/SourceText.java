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

package cherry.fsa.measure;

import cherry.fsa.scan.SourceFile;
import java.io.IOException;
import java.nio.file.Files;

/**
 * 読んだソース。
 *
 * @param failureReason ファイルを読めなかった理由。読めたら null
 */
public record SourceText(SourceFile file, LineProfile profile, String failureReason) {

    /** ソースは計測の対象なので、大きさを限らずに読む。 */
    public static SourceText read(SourceFile file) {
        try {
            return new SourceText(file, LineProfile.classify(Files.readAllBytes(file.path())), null);
        } catch (IOException e) {
            return new SourceText(
                    file,
                    LineProfile.EMPTY,
                    "cannot read file: " + e.getClass().getSimpleName());
        }
    }
}
