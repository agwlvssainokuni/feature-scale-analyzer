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

package cherry.fsa.report;

import cherry.fsa.core.Fraction;
import cherry.fsa.core.InternalException;
import cherry.fsa.json.JsonFile;
import cherry.fsa.json.Table;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/** csv のファイル（RFC 4180 の引用、UTF-8、LF）。 */
final class CsvFile {

    private static final String FORMULA_START = "=+-@\t\r";

    private CsvFile() {}

    /** @return 表計算ソフトで式として動かないように {@code '} を付けた値があったか */
    static <T> boolean write(Path path, Table<T> table, List<T> items) {
        boolean guarded = false;
        try (Writer out = new BufferedWriter(
                new OutputStreamWriter(JsonFile.create(path), StandardCharsets.UTF_8))) {
            out.write(String.join(",", table.columns().stream().map(Table.Column::name).toList()));
            out.write('\n');
            for (T item : items) {
                boolean first = true;
                for (Object value : table.row(item).values()) {
                    if (!first) {
                        out.write(',');
                    }
                    first = false;
                    String text = value == null ? "" : value.toString();
                    if (isFormula(value, text)) {
                        guarded = true;
                        text = "'" + text;
                    }
                    out.write(quoted(text));
                }
                out.write('\n');
            }
        } catch (IOException e) {
            throw new InternalException("cannot write " + path + ": " + e, e);
        }
        return guarded;
    }

    private static boolean isFormula(Object value, String text) {
        boolean number = value instanceof Fraction || value instanceof BigDecimal || value instanceof Integer;
        return !number && !text.isEmpty() && FORMULA_START.indexOf(text.charAt(0)) >= 0;
    }

    private static String quoted(String text) {
        boolean plain = text.chars().noneMatch(c -> c == ',' || c == '"' || c == '\n' || c == '\r');
        return plain ? text : '"' + text.replace("\"", "\"\"") + '"';
    }
}
