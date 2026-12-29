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

package cherry.fsa.json;

import cherry.fsa.core.Fraction;
import cherry.fsa.core.InternalException;
import cherry.fsa.core.LineAmounts;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.core.MethodSignature;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.PrettyPrinter;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;

/** JSON か JSON Lines のファイルを書く。書けないときは {@link InternalException} にする。 */
public final class JsonFile implements AutoCloseable {

    private static final JsonFactory FACTORY = JsonFactory.builder()
            .rootValueSeparator("")
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    /** 2 つの空白で字下げする。改行は OS によらず LF にする。 */
    private static final class Indented extends ObjectWriteContext.Base {
        private static final DefaultIndenter INDENTER = new DefaultIndenter("  ", "\n");

        @Override
        public boolean hasPrettyPrinter() {
            return true;
        }

        @Override
        public PrettyPrinter getPrettyPrinter() {
            return new DefaultPrettyPrinter().withArrayIndenter(INDENTER).withObjectIndenter(INDENTER);
        }
    }

    private final Path path;
    private final JsonGenerator generator;

    private JsonFile(Path path, ObjectWriteContext context, OpenOption option) {
        this.path = path;
        OutputStream out = open(path, option);
        this.generator = FACTORY.createGenerator(context, out, JsonEncoding.UTF8);
    }

    /** 新しいファイルを作る。既にあれば失敗する。 */
    public static OutputStream create(Path path) {
        return open(path, StandardOpenOption.CREATE_NEW);
    }

    private static OutputStream open(Path path, OpenOption option) {
        try {
            return new BufferedOutputStream(Files.newOutputStream(path, StandardOpenOption.WRITE, option), 1 << 16);
        } catch (IOException e) {
            throw new InternalException("cannot write " + path + ": " + e, e);
        }
    }

    /** 新しい JSON Lines のファイルに、1 件ずつ書く。 */
    public static <T> void writeLines(Path path, Table<T> table, Iterable<T> items) {
        writeLines(path, StandardOpenOption.CREATE_NEW, table, items);
    }

    /** 既にある JSON Lines のファイルの後ろに足す。 */
    public static <T> void appendLines(Path path, Table<T> table, Iterable<T> items) {
        writeLines(path, StandardOpenOption.APPEND, table, items);
    }

    private static <T> void writeLines(Path path, OpenOption option, Table<T> table, Iterable<T> items) {
        try (JsonFile file = new JsonFile(path, ObjectWriteContext.empty(), option)) {
            for (T item : items) {
                file.value(table.row(item));
                file.generator.writeRaw('\n');
            }
        } catch (JacksonException e) {
            throw new InternalException("cannot write " + path + ": " + e, e);
        }
    }

    /** 字下げつきの 1 つの JSON を新しいファイルに書く。 */
    public static void writeDocument(Path path, Map<String, ?> document) {
        try (JsonFile file = new JsonFile(path, new Indented(), StandardOpenOption.CREATE_NEW)) {
            file.value(document);
            file.generator.writeRaw('\n');
        } catch (JacksonException e) {
            throw new InternalException("cannot write " + path + ": " + e, e);
        }
    }

    private void value(Object value) {
        switch (value) {
            case null -> generator.writeNull();
            case String text -> generator.writeString(text);
            case Integer number -> generator.writeNumber(number);
            case BigDecimal number -> generator.writeNumber(number);
            case Boolean flag -> generator.writeBoolean(flag);
            case Enum<?> constant -> generator.writeString(constant.name());
            case MethodSignature _, MethodSelector _, Fraction _ -> generator.writeString(value.toString());
            case LineCounts lines -> lines(lines.code(), lines.comment(), lines.blank());
            case LineAmounts lines -> lines(lines.code(), lines.comment(), lines.blank());
            case Map<?, ?> map -> {
                generator.writeStartObject();
                map.forEach((key, entry) -> {
                    generator.writeName((String) key);
                    value(entry);
                });
                generator.writeEndObject();
            }
            case List<?> list -> {
                generator.writeStartArray();
                list.forEach(this::value);
                generator.writeEndArray();
            }
            default ->
                throw new InternalException(
                        "unexpected value " + value.getClass().getName() + " for " + path);
        }
    }

    private void lines(Object code, Object comment, Object blank) {
        generator.writeStartObject();
        generator.writeName("code");
        value(code);
        generator.writeName("comment");
        value(comment);
        generator.writeName("blank");
        value(blank);
        generator.writeEndObject();
    }

    @Override
    public void close() {
        generator.close();
    }
}
