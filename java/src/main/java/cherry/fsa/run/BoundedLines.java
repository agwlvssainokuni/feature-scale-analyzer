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

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** 1 行の長さに上限を付けて、行ごとに読む。改行のない巨大なファイルでメモリを使い切らないため。 */
final class BoundedLines implements AutoCloseable {

    static final int MAX_LINE_BYTES = 1024 * 1024;

    private static final String FIX = "analyze を実行し直して中間データを作り直してください。";

    private final Path file;
    private final InputStream in;
    private int lineNumber;

    private BoundedLines(Path file, InputStream in) {
        this.file = file;
        this.in = in;
    }

    static BoundedLines open(Path file) {
        if (!Files.isRegularFile(file)) {
            throw problem(file, null, "中間データのファイルがありません。");
        }
        try {
            return new BoundedLines(file, new BufferedInputStream(Files.newInputStream(file), 1 << 16));
        } catch (IOException e) {
            throw unreadable(file, e);
        }
    }

    /** 次の行（改行を除く）。なければ null。 */
    byte[] next() {
        ByteArrayOutputStream line = new ByteArrayOutputStream(256);
        try {
            int b = in.read();
            if (b < 0) {
                return null;
            }
            lineNumber++;
            for (; b >= 0 && b != '\n'; b = in.read()) {
                if (line.size() == MAX_LINE_BYTES) {
                    throw problem(file, lineNumber, "1 行が長すぎます（上限 1 MB）。");
                }
                line.write(b);
            }
        } catch (IOException e) {
            throw unreadable(file, e);
        }
        return line.toByteArray();
    }

    /** 最後に返した行の番号（1 から）。 */
    int lineNumber() {
        return lineNumber;
    }

    private static InputException unreadable(Path file, IOException e) {
        return problem(file, null, "ファイルを読めません（" + e.getClass().getSimpleName() + "）。");
    }

    private static InputException problem(Path file, Integer line, String reason) {
        return new InputException(DisplayText.quote(file.toString()), line, null, reason, FIX);
    }

    @Override
    public void close() {
        try {
            in.close();
        } catch (IOException e) {
            throw unreadable(file, e);
        }
    }
}
